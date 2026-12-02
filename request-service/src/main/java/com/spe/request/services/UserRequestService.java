package com.spe.request.services;

import com.spe.request.exceptions.ApiException;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Updated;
import com.spe.request.security.AuthUser;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** What a user can do with their own request: cancel it (Q8) or retry it (Q9). */
@Service
public class UserRequestService {

    private static final Set<RequestStatus> CANCELLABLE = Set.of(
            RequestStatus.PENDING, RequestStatus.MATCHED, RequestStatus.ACCEPTED, RequestStatus.UNFULFILLED);

    private final RequestStore requests;
    private final SettlementService settlement;
    private final EventService events;
    private final Clock clock;
    private final RequestMetrics metrics;

    public UserRequestService(RequestStore requests, SettlementService settlement, EventService events, Clock clock,
                              RequestMetrics metrics) {
        this.requests = requests;
        this.settlement = settlement;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Q8. Allowed until goods are picked up. While matching or requeuing is mid-way the request is
     * busy (409, retry shortly). Reservations are released afterwards and everyone involved is told.
     */
    public StatusResponse cancel(AuthUser user, String id) {
        EmergencyRequest before = requests.get(id);
        requireOwner(user, before);
        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getStatus() == RequestStatus.CANCELLED) {
                return Optional.empty();
            }
            if (r.getStatus() == RequestStatus.MATCHING || r.getStatus() == RequestStatus.REQUEUING) {
                throw ApiException.conflict("busy, retry shortly");
            }
            if (!CANCELLABLE.contains(r.getStatus())) {
                throw ApiException.conflict("a " + r.getStatus() + " request cannot be cancelled");
            }
            if (r.anyPickedUp()) {
                throw ApiException.conflict("goods already picked up");
            }
            r.setStatus(RequestStatus.CANCELLED);
            r.setCancelledAt(Times.now(clock));
            r.setReleasePending(true); // allocations are kept so the release knows what to give back
            return Optional.of(r);
        });
        settlement.finishRelease(id);
        if (u.changed()) {
            metrics.finished(before, "CANCELLED");
            events.notifyParticipants(before, "REQUEST_CANCELLED");
        }
        return new StatusResponse(u.doc().value().getStatus());
    }

    /** Q9. An UNFULFILLED request starts a fresh 2-hour search, open to every volunteer again. */
    public StatusResponse retry(AuthUser user, String id) {
        requireOwner(user, requests.get(id));
        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getStatus() == RequestStatus.PENDING) {
                return Optional.empty();
            }
            if (r.getStatus() != RequestStatus.UNFULFILLED) {
                throw ApiException.conflict("only UNFULFILLED requests can be retried");
            }
            r.setStatus(RequestStatus.PENDING);
            r.setMatchAttempts(0);
            r.setMatchingSince(Times.now(clock));
            r.setRejectedVolunteerIds(new ArrayList<>());
            return Optional.of(r);
        });
        if (u.changed()) {
            events.publishRequestCreated(u.doc().value()); // a lost publish is redone by the maintenance loop
        }
        return new StatusResponse(u.doc().value().getStatus());
    }

    private static void requireOwner(AuthUser user, EmergencyRequest r) {
        if (!user.id().equals(r.getUserId())) {
            throw ApiException.forbidden("not your request");
        }
    }
}
