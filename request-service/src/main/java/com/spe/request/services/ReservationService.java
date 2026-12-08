package com.spe.request.services;

import com.spe.request.models.enums.ResourceStatus;
import com.spe.request.models.enums.VolunteerStatus;
import com.spe.request.models.records.HandoverLogEntry;
import com.spe.request.models.records.Resource;
import com.spe.request.models.records.Volunteer;
import com.spe.request.repository.StorageRepository;
import com.spe.request.services.domain.Numbers;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * The reservation operations this service needs (C8). The Matching Service reserves; this service
 * gives back or finalises. Each one is idempotent: the reservation marker inside the record
 * (reservations[requestId], active_request_ids) says whether it still has to be done, so running
 * one twice (a retry, a crash, two replicas) changes nothing the second time.
 *
 * The histories (a resource's handover_log, a volunteer's past_request_ids) are written in the same
 * update that removes the marker, so each handover or finished task is recorded exactly once.
 */
@Service
public class ReservationService {

    /** How much history a record keeps: enough to look back, small enough to stay one record. */
    public static final int MAX_HANDOVER_LOG = 100;
    public static final int MAX_PAST_TASKS = 50;

    private final StorageRepository storage;
    private final Clock clock;

    public ReservationService(StorageRepository storage, Clock clock) {
        this.storage = storage;
        this.clock = clock;
    }

    /** Undo: the reserved quantity goes back into stock. */
    public void releaseResource(String resourceId, String requestId) {
        storage.update(resourceId, Resource.class, r -> {
            Double qty = r.getReservations().remove(requestId);
            if (qty == null) {
                return Optional.empty();
            }
            r.setQuantityAvailable(Numbers.round3(r.getQuantityAvailable() + qty));
            r.setStatus(ResourceStatus.derive(r.getStatus(), r.getQuantityAvailable()));
            return Optional.of(r);
        });
    }

    /**
     * Handed over: the quantity stays deducted (it was taken at reserve time); the marker goes, and
     * the handover joins the resource's log. {@code occupies}: beds at check-in, which the guest
     * holds until they check out (returnBeds).
     */
    public void consumeReservation(String resourceId, String requestId, boolean occupies) {
        Instant now = Times.now(clock);
        storage.update(resourceId, Resource.class, r -> {
            Double qty = r.getReservations().remove(requestId);
            if (qty == null) {
                return Optional.empty();
            }
            if (occupies) {
                r.getOccupants().put(requestId, qty);
            }
            List<HandoverLogEntry> log = r.getHandoverLog();
            log.add(new HandoverLogEntry(requestId, qty, now));
            if (log.size() > MAX_HANDOVER_LOG) {
                log.subList(0, log.size() - MAX_HANDOVER_LOG).clear(); // drop the oldest
            }
            return Optional.of(r);
        });
    }

    /** A guest checked out: their beds go back into the shelter's stock (once: the occupant marker goes). */
    public void returnBeds(String resourceId, String requestId) {
        storage.update(resourceId, Resource.class, r -> {
            Double beds = r.getOccupants().remove(requestId);
            if (beds == null) {
                return Optional.empty();
            }
            r.setQuantityAvailable(Numbers.round3(r.getQuantityAvailable() + beds));
            r.setStatus(ResourceStatus.derive(r.getStatus(), r.getQuantityAvailable()));
            return Optional.of(r);
        });
    }

    /**
     * The volunteer gets the request's load back (and a successful run if it was completed). With
     * {@code keepInHistory} the request joins their past tasks.
     */
    public void releaseVolunteer(String volunteerId, String requestId, double load, boolean completed, boolean keepInHistory) {
        storage.update(volunteerId, Volunteer.class, v -> {
            if (!v.getActiveRequestIds().remove(requestId)) {
                return Optional.empty();
            }
            v.setCurrentCapacity(Numbers.round3(v.getCurrentCapacity() + load));
            if (completed) {
                v.setSuccessfulRuns(v.getSuccessfulRuns() + 1);
            }
            if (keepInHistory && !v.getPastRequestIds().contains(requestId)) {
                v.getPastRequestIds().addFirst(requestId);
                while (v.getPastRequestIds().size() > MAX_PAST_TASKS) {
                    v.getPastRequestIds().removeLast();
                }
            }
            v.setAvailableStatus(VolunteerStatus.derive(v.getAvailableStatus(), v.getCurrentCapacity()));
            return Optional.of(v);
        });
    }
}
