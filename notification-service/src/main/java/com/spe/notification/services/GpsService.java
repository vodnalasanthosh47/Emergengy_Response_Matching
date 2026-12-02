package com.spe.notification.services;

import com.spe.notification.exceptions.NotFoundException;
import com.spe.notification.messaging.BrokerStatus;
import com.spe.notification.messaging.Exchanges;
import com.spe.notification.messaging.MessagePublisher;
import com.spe.notification.messaging.PublishFailedException;
import com.spe.notification.models.messages.GpsFrame;
import com.spe.notification.models.messages.TrackingFrame;
import com.spe.notification.models.records.RequestOwner;
import com.spe.notification.models.records.Volunteer;
import com.spe.notification.repository.StorageRepository;
import com.spe.notification.services.domain.Times;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

/**
 * GPS frames from a volunteer's socket (N5). A frame for one of their requests that is underway
 * (accepted, not finished) is passed to whoever watches it (live_tracking.exchange, transient:
 * the next frame replaces a lost one); every frame, idle or not, may become a position snapshot
 * (N7). Frames for a request that is not theirs are not forwarded, so nobody can fake a position on
 * someone else's delivery; frames for an offer not yet accepted are not either, so the requester
 * cannot watch a volunteer who may still say no.
 */
@Service
public class GpsService {

    /** Per-connection state: who is sending, and their active requests as last read. */
    public static final class Session {
        private final String volunteerId;
        private Set<String> active;

        Session(String volunteerId, Set<String> active) {
            this.volunteerId = volunteerId;
            this.active = active;
        }

        public String volunteerId() {
            return volunteerId;
        }
    }

    private final StorageRepository storage;
    private final MessagePublisher publisher;
    private final BrokerStatus broker;
    private final SnapshotService snapshots;
    private final Clock clock;
    private final AtomicInteger openSockets = new AtomicInteger();
    private final Counter forwardedFrames;
    private final Counter keptFrames;

    public GpsService(StorageRepository storage, MessagePublisher publisher, BrokerStatus broker,
                      SnapshotService snapshots, Clock clock, MeterRegistry metrics) {
        this.storage = storage;
        this.publisher = publisher;
        this.broker = broker;
        this.snapshots = snapshots;
        this.clock = clock;
        Gauge.builder("relieflink.gps.sockets", openSockets, AtomicInteger::get)
                .description("Volunteers' GPS sockets open on this replica").register(metrics);
        this.forwardedFrames = frames(metrics, "true");
        this.keptFrames = frames(metrics, "false");
    }

    /** relieflink_gps_frames_total{forwarded}: forwarded to someone watching live, or only snapshotted. */
    private static Counter frames(MeterRegistry metrics, String forwarded) {
        return Counter.builder("relieflink.gps.frames").description("GPS frames received")
                .tag("forwarded", forwarded).register(metrics);
    }

    public Session open(String volunteerId) {
        openSockets.incrementAndGet();
        return new Session(volunteerId, activeRequests(volunteerId));
    }

    public void close(Session session) {
        openSockets.decrementAndGet();
        snapshots.forget(session.volunteerId);
    }

    /** Returns true if the frame was forwarded to live tracking. */
    public boolean handle(Session session, GpsFrame frame) {
        if (!frame.valid()) {
            return false;
        }
        boolean forwarded = false;
        String requestId = frame.requestId();
        if (requestId != null && !requestId.isBlank()) {
            if (!session.active.contains(requestId)) {
                session.active = activeRequests(session.volunteerId); // assigned since we last looked?
            }
            if (session.active.contains(requestId) && broker.isUp()) {
                forwarded = forward(session.volunteerId, requestId, frame);
            }
        }
        snapshots.maybeSnapshot(session.volunteerId, frame.lat(), frame.lng());
        (forwarded ? forwardedFrames : keptFrames).increment();
        return forwarded;
    }

    private boolean forward(String volunteerId, String requestId, GpsFrame frame) {
        try {
            publisher.publishTransient(Exchanges.LIVE_TRACKING, Exchanges.trackingKey(requestId),
                    new TrackingFrame(volunteerId, requestId, frame.lat(), frame.lng(), Times.now(clock)));
            return true;
        } catch (PublishFailedException e) {
            return false; // frames are simply dropped during a broker outage
        }
    }

    /** The volunteer's requests that are underway (one read per active request, at most a few). */
    private Set<String> activeRequests(String volunteerId) {
        Set<String> underway = new HashSet<>();
        try {
            for (String id : storage.get(volunteerId, Volunteer.class).value().getActiveRequestIds()) {
                if (isUnderway(id)) {
                    underway.add(id);
                }
            }
        } catch (NotFoundException e) {
            // volunteer gone: nothing to forward
        }
        return underway;
    }

    private boolean isUnderway(String requestId) {
        try {
            return storage.get(requestId, RequestOwner.class).value().underway();
        } catch (NotFoundException e) {
            return false;
        }
    }
}
