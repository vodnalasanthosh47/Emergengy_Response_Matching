package com.spe.request.services;

import com.spe.request.exceptions.ApiException;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Updated;
import com.spe.request.repository.StorageRepository;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Takes a request away from its volunteer and sends it back to matching (Q3, Q12): after a reject,
 * an abandon, or an acceptance/pickup timeout.
 */
@Service
public class RequeueService {

    private final StorageRepository storage;
    private final SettlementService settlement;
    private final EventService events;

    public RequeueService(StorageRepository storage, SettlementService settlement, EventService events) {
        this.storage = storage;
        this.settlement = settlement;
        this.events = events;
    }

    /**
     * Q3. Locks the request into REQUEUING first, so a pickup or cancel arriving meanwhile is
     * refused and stock is never released while goods are being handed over. Returns whether this
     * call made the change. 409 if the request is not in one of {@code from} for this volunteer.
     */
    public boolean unassignAndRequeue(String requestId, String volunteerId, Set<RequestStatus> from) {
        Updated<EmergencyRequest> u = storage.update(requestId, EmergencyRequest.class, r -> {
            if (r.getStatus() == RequestStatus.REQUEUING && r.getRejectedVolunteerIds().contains(volunteerId)) {
                return Optional.empty(); // our own retry
            }
            if (!from.contains(r.getStatus()) || !r.assignedTo(volunteerId)) {
                throw ApiException.conflict("request is not " + from + " for this volunteer");
            }
            if (r.anyPickedUp()) {
                throw ApiException.conflict("goods already picked up");
            }
            r.setStatus(RequestStatus.REQUEUING);
            r.getRejectedVolunteerIds().add(volunteerId); // never offered to this volunteer again
            return Optional.of(r);
        });
        finishRequeue(requestId);
        return u.changed();
    }

    /**
     * Q12. Releases everything (nothing was picked up), clears the assignment, back to PENDING,
     * and republishes. Also run by the maintenance loop for requeues interrupted by a crash.
     */
    public void finishRequeue(String requestId) {
        EmergencyRequest before = storage.get(requestId, EmergencyRequest.class).value();
        if (before.getStatus() != RequestStatus.REQUEUING) {
            return;
        }
        settlement.settle(before, false, false); // taken off them: not one of their past tasks
        Updated<EmergencyRequest> u = storage.update(requestId, EmergencyRequest.class, r -> {
            if (r.getStatus() != RequestStatus.REQUEUING) {
                return Optional.empty();
            }
            r.setStatus(RequestStatus.PENDING);
            r.setAllocations(new ArrayList<>());
            r.setAssignedVolunteerId(null);
            r.setVolunteerLoad(0);
            r.setPickupOtp(null);
            r.setMatchedAt(null);
            r.setAcceptedAt(null);
            return Optional.of(r);
        });
        if (u.changed()) {
            events.publishRequestCreated(u.doc().value()); // a lost publish is redone by the maintenance loop
            events.notifyParticipants(before, "TASK_WITHDRAWN");
        }
    }
}
