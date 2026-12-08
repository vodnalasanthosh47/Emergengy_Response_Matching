package com.spe.matching.services;

import com.spe.matching.config.AppProperties;
import com.spe.matching.messaging.MessagePublisher;
import com.spe.matching.messaging.Queues;
import com.spe.matching.models.enums.RequestStatus;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Updated;
import com.spe.matching.repository.StorageRepository;
import com.spe.matching.services.domain.MatchSchedule;
import com.spe.matching.services.domain.Times;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;

/**
 * An attempt found nothing, or lost a race for the stock (M8). Gives back anything reserved,
 * counts the attempt, and either schedules the next one through a delay queue (waiting longer as
 * attempts grow, never more than one message in flight) or, after MATCH_WINDOW of searching,
 * gives up with UNFULFILLED.
 */
@Service
public class NoMatchService {

    private final StorageRepository storage;
    private final ReservationService reservations;
    private final MessagePublisher publisher;
    private final EventService events;
    private final MatchMetrics metrics;
    private final Clock clock;
    private final Duration matchWindow;

    public NoMatchService(StorageRepository storage, ReservationService reservations, MessagePublisher publisher,
                          EventService events, MatchMetrics metrics, Clock clock, AppProperties props) {
        this.storage = storage;
        this.reservations = reservations;
        this.publisher = publisher;
        this.events = events;
        this.metrics = metrics;
        this.clock = clock;
        this.matchWindow = props.matching().matchWindow();
    }

    /**
     * @param expected the status this attempt saw (PENDING: nothing found; MATCHING: a reservation
     *                 failed). If the request has moved on since (another consumer took it, the
     *                 user cancelled), it is no longer this attempt's to touch.
     */
    public void handle(String requestId, RequestStatus expected) {
        EmergencyRequest req = storage.get(requestId, EmergencyRequest.class).value();
        if (req.getStatus() != expected) {
            return;
        }
        reservations.releaseAll(req);

        Instant now = Times.now(clock);
        AtomicBoolean scheduleRetry = new AtomicBoolean();
        Updated<EmergencyRequest> done = storage.update(requestId, EmergencyRequest.class, r -> {
            if (r.getStatus() != expected) {
                return Optional.empty();
            }
            r.setAllocations(new ArrayList<>());
            r.setAssignedVolunteerId(null);
            r.setVolunteerLoad(0);
            r.setPickupOtp(null);
            r.setMatchAttempts(r.getMatchAttempts() + 1);
            if (r.getMatchingSince() == null) {
                r.setMatchingSince(now); // older record: start the window now
            }
            boolean windowOver = !now.isBefore(r.getMatchingSince().plus(matchWindow));
            r.setStatus(windowOver ? RequestStatus.UNFULFILLED : RequestStatus.PENDING);
            // An early try (new supply) while a retry message is still on its way: that message is
            // the next try, so no second one is sent. Otherwise messages would multiply.
            boolean retryInFlight = r.getRetryDueAt() != null && r.getRetryDueAt().isAfter(now);
            scheduleRetry.set(!windowOver && !retryInFlight);
            if (scheduleRetry.get()) {
                r.setRetryDueAt(now.plus(MatchSchedule.forAttempts(r.getMatchAttempts()).delay()));
            }
            return Optional.of(r);
        });
        if (!done.changed()) {
            return;
        }

        EmergencyRequest r = done.doc().value();
        if (r.getStatus() == RequestStatus.UNFULFILLED) {
            metrics.unfulfilled(r);
            events.notify(EventService.USER, r.getUserId(), "UNFULFILLED", Map.of("request_id", requestId));
            return;
        }
        metrics.noMatch(r);
        if (scheduleRetry.get()) {
            scheduleRetry(r);
        }
    }

    /**
     * Parks the request in the delay queue for its attempt count; it comes back as a new
     * request.created when the queue's TTL runs out. A publish failure propagates, so the message
     * being processed is handed on instead (and the request, now PENDING, is retried from that).
     */
    private void scheduleRetry(EmergencyRequest r) {
        MatchSchedule now = MatchSchedule.forAttempts(r.getMatchAttempts());
        publisher.publish(Queues.DEFAULT_EXCHANGE, now.retryQueue(), Map.of(
                "request_id", r.getRequestId(), "type", r.getType(), "geoCell", r.getLocation().geoCell()));
    }
}
