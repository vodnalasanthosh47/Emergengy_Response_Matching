package com.spe.matching.services;

import com.spe.matching.exceptions.NotFoundException;
import com.spe.matching.exceptions.ReservationConflictException;
import com.spe.matching.models.enums.ResourceStatus;
import com.spe.matching.models.enums.VolunteerStatus;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.Allocation;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.repository.StorageRepository;
import com.spe.matching.services.domain.Numbers;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Takes and gives back stock and volunteer capacity (C8, the saga steps of M7 and M8). Records
 * live on different shards, so there is no transaction across them: each step is one
 * version-checked write, and the marker it leaves (reservations[requestId], active_request_ids)
 * makes running it twice harmless.
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final StorageRepository storage;

    public ReservationService(StorageRepository storage) {
        this.storage = storage;
    }

    /**
     * M7: reserves every allocation, then the volunteer. False if any of them was taken first
     * (or has gone); the caller then compensates with releaseAll.
     */
    public boolean reserveAll(EmergencyRequest req) {
        try {
            for (Allocation a : req.getAllocations()) {
                reserveResource(a.getResourceId(), req.getRequestId(), a.getQuantity());
            }
            if (req.getAssignedVolunteerId() != null) {
                reserveVolunteer(req.getAssignedVolunteerId(), req.getRequestId(), req.getVolunteerLoad());
            }
            return true;
        } catch (ReservationConflictException | NotFoundException e) {
            log.info("reservation for {} failed: {}", req.getRequestId(), e.getMessage());
            return false;
        }
    }

    /** M8 compensation: gives back whatever reserveAll managed to take. Safe to run any number of times. */
    public void releaseAll(EmergencyRequest req) {
        for (Allocation a : req.getAllocations()) {
            try {
                releaseResource(a.getResourceId(), req.getRequestId());
            } catch (NotFoundException e) {
                log.warn("release for {}: resource {} no longer exists", req.getRequestId(), a.getResourceId());
            }
        }
        if (req.getAssignedVolunteerId() != null) {
            try {
                releaseVolunteer(req.getAssignedVolunteerId(), req.getRequestId(), req.getVolunteerLoad());
            } catch (NotFoundException e) {
                log.warn("release for {}: volunteer {} no longer exists", req.getRequestId(), req.getAssignedVolunteerId());
            }
        }
    }

    void reserveResource(String resourceId, String requestId, double qty) {
        storage.update(resourceId, Resource.class, r -> {
            if (r.getReservations().containsKey(requestId)) {
                return Optional.empty();
            }
            if (r.getStatus() != ResourceStatus.AVAILABLE || r.getQuantityAvailable() < qty) {
                throw new ReservationConflictException("not enough left at " + resourceId);
            }
            r.getReservations().put(requestId, qty);
            r.setQuantityAvailable(Numbers.round3(r.getQuantityAvailable() - qty));
            r.setStatus(ResourceStatus.derive(r.getStatus(), r.getQuantityAvailable()));
            return Optional.of(r);
        });
    }

    void releaseResource(String resourceId, String requestId) {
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

    void reserveVolunteer(String volunteerId, String requestId, double load) {
        storage.update(volunteerId, Volunteer.class, v -> {
            if (v.getActiveRequestIds().contains(requestId)) {
                return Optional.empty();
            }
            if (v.getAvailableStatus() != VolunteerStatus.AVAILABLE || v.getCurrentCapacity() < load) {
                throw new ReservationConflictException("volunteer " + volunteerId + " is busy");
            }
            v.getActiveRequestIds().add(requestId);
            v.setCurrentCapacity(Numbers.round3(v.getCurrentCapacity() - load));
            v.setAvailableStatus(VolunteerStatus.derive(v.getAvailableStatus(), v.getCurrentCapacity()));
            return Optional.of(v);
        });
    }

    void releaseVolunteer(String volunteerId, String requestId, double load) {
        storage.update(volunteerId, Volunteer.class, v -> {
            if (!v.getActiveRequestIds().remove(requestId)) {
                return Optional.empty();
            }
            v.setCurrentCapacity(Numbers.round3(v.getCurrentCapacity() + load));
            v.setAvailableStatus(VolunteerStatus.derive(v.getAvailableStatus(), v.getCurrentCapacity()));
            return Optional.of(v);
        });
    }
}
