package com.spe.request.services;

import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.requests.Allocation;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.repository.StorageRepository;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Gives up a request's reservations (C9) and finishes cancelled or completed requests (Q13).
 * Every step is idempotent, so a settlement interrupted by a crash is simply run again.
 */
@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);

    private final StorageRepository storage;
    private final ReservationService reservations;

    public SettlementService(StorageRepository storage, ReservationService reservations) {
        this.storage = storage;
        this.reservations = reservations;
    }

    /**
     * C9: stock that was handed over stays deducted (consume); stock never collected goes back
     * (release); the volunteer gets its load back. {@code keepInHistory}: the task ended for good
     * (completed or cancelled), so it joins the volunteer's past tasks; not after an unassign.
     */
    public void settle(EmergencyRequest req, boolean completed, boolean keepInHistory) {
        for (Allocation a : req.getAllocations()) {
            try {
                if (a.pickedUp()) {
                    reservations.consumeReservation(a.getResourceId(), req.getRequestId(), req.getMode() == FulfilmentMode.DIRECT);
                } else {
                    reservations.releaseResource(a.getResourceId(), req.getRequestId());
                }
            } catch (NotFoundException e) {
                log.warn("settle {}: resource {} no longer exists", req.getRequestId(), a.getResourceId());
            }
        }
        if (req.getAssignedVolunteerId() != null) {
            try {
                reservations.releaseVolunteer(req.getAssignedVolunteerId(), req.getRequestId(),
                        req.getVolunteerLoad(), completed, keepInHistory);
            } catch (NotFoundException e) {
                log.warn("settle {}: volunteer {} no longer exists", req.getRequestId(), req.getAssignedVolunteerId());
            }
        }
    }

    /** Q13: settle a CANCELLED or COMPLETED request flagged releasePending, then clear the flag. */
    public void finishRelease(String requestId) {
        EmergencyRequest req = storage.get(requestId, EmergencyRequest.class).value();
        if (!req.isReleasePending()) {
            return;
        }
        boolean completed = req.getStatus() == RequestStatus.COMPLETED;
        // A cancelled offer the volunteer never accepted is not one of their tasks.
        settle(req, completed, completed || req.getAcceptedAt() != null);
        storage.update(requestId, EmergencyRequest.class, r -> {
            if (!r.isReleasePending()) {
                return Optional.empty();
            }
            r.setReleasePending(false);
            return Optional.of(r);
        });
    }
}
