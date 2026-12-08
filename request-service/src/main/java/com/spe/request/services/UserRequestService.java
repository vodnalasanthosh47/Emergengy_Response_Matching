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
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** What a user can do with their own request: cancel it (Q8), retry it (Q9), or leave the shelter (Q16). */
@Service
public class UserRequestService {

    private static final Set<RequestStatus> CANCELLABLE = Set.of(
            RequestStatus.PENDING, RequestStatus.MATCHED, RequestStatus.ACCEPTED, RequestStatus.UNFULFILLED);

    private final RequestStore requests;
    private final SettlementService settlement;
    private final EventService events;
    private final Clock clock;
    private final RequestMetrics metrics;
    private final ReservationService reservations;
    private final StorageRepository storage;

    public UserRequestService(RequestStore requests, SettlementService settlement, EventService events, Clock clock,
                              RequestMetrics metrics, ReservationService reservations, StorageRepository storage) {
        this.requests = requests;
        this.settlement = settlement;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
        this.reservations = reservations;
        this.storage = storage;
    }

    /**
     * Q8. Allowed until goods are picked up. While matching or requeuing is mid-way the request is
     * busy (409, retry shortly). Reservations are released afterwards and everyone involved is told.
     */
    public StatusResponse cancel(AuthUser user, String id) {
        EmergencyRequest before = requests.get(id);
        requireOwner(user, before);
        StatusResponse res = doCancel(id, before);
        if (before.getRideRequestId() != null) {
            cancelLinked(before.getRideRequestId()); // no bed, no ride to it
        }
        return res;
    }

    /**
     * Cancels a request on the system's behalf (a shelter booking ended, so its ride goes too),
     * if it can still be cancelled. Returns whether it is cancelled now; a ride already under way,
     * or one busy being matched (the ride linker tries again), is left as it is.
     */
    public boolean cancelLinked(String id) {
        try {
            return doCancel(id, requests.get(id)).status() == RequestStatus.CANCELLED;
        } catch (ApiException e) {
            return false;
        }
    }

    private StatusResponse doCancel(String id, EmergencyRequest before) {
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

    /**
     * Q16. A guest leaves the shelter: the booking is marked checked out first (checkoutPending),
     * then the beds go back into the shelter's stock, where matching can offer them again. The
     * guest does it, or the shelter's organisation for a guest who left without saying so. Safe to
     * repeat; an interrupted return is finished by the maintenance loop.
     */
    public StatusResponse checkout(AuthUser caller, String id) {
        EmergencyRequest before = requests.get(id);
        boolean byShelter = AuthUser.ORGANISATION.equals(caller.role());
        if (byShelter) {
            requireShelterOwner(caller, before);
        } else {
            requireOwner(caller, before);
        }
        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getCheckedOutAt() != null) {
                return Optional.empty();
            }
            if (r.getMode() != FulfilmentMode.DIRECT || r.getStatus() != RequestStatus.COMPLETED) {
                throw ApiException.conflict("only a shelter stay you have checked in to can be ended");
            }
            r.setCheckedOutAt(Times.now(clock));
            r.setCheckoutPending(true);
            return Optional.of(r);
        });
        finishCheckout(id);
        if (u.changed()) {
            if (byShelter) {
                events.notify(AuthUser.USER, before.getUserId(), "CHECKED_OUT_BY_SHELTER", id);
            } else {
                events.notifyOrganisations(before, "GUEST_CHECKED_OUT");
            }
        }
        return new StatusResponse(u.doc().value().getStatus());
    }

    /** Gives a checked-out guest's beds back, then clears checkoutPending. */
    public void finishCheckout(String id) {
        EmergencyRequest r = requests.get(id);
        if (!r.isCheckoutPending()) {
            return;
        }
        for (Allocation a : r.getAllocations()) {
            try {
                reservations.returnBeds(a.getResourceId(), id);
            } catch (NotFoundException e) {
                // the shelter was removed: nothing to give back
            }
        }
        requests.update(id, v -> {
            if (!v.isCheckoutPending()) {
                return Optional.empty();
            }
            v.setCheckoutPending(false);
            return Optional.of(v);
        });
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

    /** The caller runs the shelter this booking is at. */
    private void requireShelterOwner(AuthUser org, EmergencyRequest r) {
        boolean owns = false;
        if (r.getMode() == FulfilmentMode.DIRECT && !r.getAllocations().isEmpty()) {
            try {
                Resource shelter = storage.get(r.getAllocations().getFirst().getResourceId(), Resource.class).value();
                owns = org.id().equals(shelter.getProviderOrgId());
            } catch (NotFoundException e) {
                owns = false;
            }
        }
        if (!owns) {
            throw ApiException.forbidden("not a guest at your shelter");
        }
    }

    private static void requireOwner(AuthUser user, EmergencyRequest r) {
        if (!user.id().equals(r.getUserId())) {
            throw ApiException.forbidden("not your request");
        }
    }
}
