package com.spe.request.services;

import com.spe.request.exceptions.ApiException;
import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.records.Resource;
import com.spe.request.models.requests.Allocation;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Updated;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * What an organisation does when stock leaves its hands: confirm a volunteer's pickup with the
 * volunteer's OTP (Q4), or check a user into a shelter with the user's OTP (Q7).
 */
@Service
public class HandoverService {

    private static final Set<RequestStatus> PICKUP_STATES = Set.of(RequestStatus.ACCEPTED, RequestStatus.IN_TRANSIT);

    private final RequestStore requests;
    private final StorageRepository storage;
    private final ReservationService reservations;
    private final SettlementService settlement;
    private final OtpService otps;
    private final EventService events;
    private final Clock clock;
    private final RequestMetrics metrics;

    public HandoverService(RequestStore requests, StorageRepository storage, ReservationService reservations,
                           SettlementService settlement, OtpService otps, EventService events, Clock clock,
                           RequestMetrics metrics) {
        this.requests = requests;
        this.storage = storage;
        this.reservations = reservations;
        this.settlement = settlement;
        this.otps = otps;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Q4. The request is updated first (pickedUpAt set; IN_TRANSIT once everything is collected),
     * which blocks an unassign or cancel; only then is the resource's reservation consumed. That
     * second step is idempotent and always runs, so a retry finishes an interrupted pickup.
     */
    public StatusResponse pickup(AuthUser org, String id, String resourceId, String pickupOtp) {
        EmergencyRequest req = requests.get(id);
        if (req.getMode() != FulfilmentMode.DELIVERY) {
            throw ApiException.conflict("only deliveries have pickups");
        }
        if (req.allocationFor(resourceId).isEmpty()) {
            throw new NotFoundException("this resource is not part of the request");
        }
        requireOwner(org, resourceId);
        otps.verify(id, OtpService.Field.PICKUP, pickupOtp);

        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (!PICKUP_STATES.contains(r.getStatus())) {
                throw ApiException.conflict("the request is not waiting for a pickup");
            }
            Allocation a = r.allocationFor(resourceId).orElseThrow(() -> ApiException.conflict("allocation changed"));
            if (a.pickedUp()) {
                return Optional.empty();
            }
            Instant now = Times.now(clock);
            a.setPickedUpAt(now);
            if (r.allPickedUp()) {
                r.setStatus(RequestStatus.IN_TRANSIT);
                r.setInTransitAt(now);
            }
            return Optional.of(r);
        });
        reservations.consumeReservation(resourceId, id, false); // goods leave with the volunteer

        RequestStatus status = u.doc().value().getStatus();
        if (u.changed()) {
            events.notify(AuthUser.VOLUNTEER, req.getAssignedVolunteerId(), "PICKUP_CONFIRMED",
                    Map.of("request_id", id, "resource_id", resourceId));
            if (status == RequestStatus.IN_TRANSIT) {
                events.notify(AuthUser.USER, req.getUserId(), "EN_ROUTE", id);
            }
        }
        return new StatusResponse(status);
    }

    /**
     * Q7. SHELTER only: the user shows their delivery_otp at the door. The allocation is marked
     * picked up ("checked in"), so the settlement consumes the beds instead of releasing them.
     */
    public StatusResponse checkin(AuthUser org, String id, String deliveryOtp) {
        EmergencyRequest req = requests.get(id);
        if (req.getMode() != FulfilmentMode.DIRECT || req.getAllocations().isEmpty()) {
            throw ApiException.conflict("only shelter bookings are checked in");
        }
        requireOwner(org, req.getAllocations().getFirst().getResourceId());
        if (req.getStatus() == RequestStatus.COMPLETED) {
            settlement.finishRelease(id);
            return new StatusResponse(RequestStatus.COMPLETED);
        }
        otps.verify(id, OtpService.Field.DELIVERY, deliveryOtp);

        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getStatus() == RequestStatus.COMPLETED) {
                return Optional.empty();
            }
            if (r.getStatus() != RequestStatus.MATCHED) {
                throw ApiException.conflict("the booking is no longer open");
            }
            Instant now = Times.now(clock);
            r.getAllocations().getFirst().setPickedUpAt(now);
            r.setStatus(RequestStatus.COMPLETED);
            r.setCompletedAt(now);
            r.setReleasePending(true);
            return Optional.of(r);
        });
        settlement.finishRelease(id);
        if (u.changed()) {
            metrics.finished(req, "COMPLETED");
            events.notify(AuthUser.USER, req.getUserId(), "COMPLETED", id);
        }
        return new StatusResponse(RequestStatus.COMPLETED);
    }

    private void requireOwner(AuthUser org, String resourceId) {
        String owner = storage.get(resourceId, Resource.class).value().getProviderOrgId();
        if (!org.id().equals(owner)) {
            throw ApiException.forbidden("not your resource");
        }
    }
}
