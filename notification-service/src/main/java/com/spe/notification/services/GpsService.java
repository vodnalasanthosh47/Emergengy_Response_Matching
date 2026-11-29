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
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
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

    public GpsService(StorageRepository storage, MessagePublisher publisher, BrokerStatus broker,
                      SnapshotService snapshots, Clock clock) {
        this.storage = storage;
        this.publisher = publisher;
        this.broker = broker;
        this.snapshots = snapshots;
        this.clock = clock;
    }

    public Session open(String volunteerId) {
        return new Session(volunteerId, activeRequests(volunteerId));
    }

    public void close(Session session) {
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
