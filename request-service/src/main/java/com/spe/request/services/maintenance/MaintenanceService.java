package com.spe.request.services.maintenance;

import com.spe.request.config.AppProperties;
import com.spe.request.exceptions.ApiException;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Stored;
import com.spe.request.models.storage.Updated;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import com.spe.request.services.EventService;
import com.spe.request.services.RequestStore;
import com.spe.request.services.RequeueService;
import com.spe.request.services.SettlementService;
import com.spe.request.services.UserRequestService;
import com.spe.request.services.rides.ShelterRideService;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The maintenance loop (Q14): enforces timeouts and finishes work a crash or a broker outage left
 * half-done. Every change is version-checked and idempotent, so all replicas can run it at once;
 * notifications go out only from the run that actually made a change.
 */
@Service
public class MaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceService.class);

    private final StorageRepository storage;
    private final RequestStore requests;
    private final RequeueService requeue;
    private final SettlementService settlement;
    private final UserRequestService userRequests;
    private final ShelterRideService rides;
    private final EventService events;
    private final Clock clock;
    private final AppProperties.Maintenance cfg;
    private final int queryLimit;

    public MaintenanceService(StorageRepository storage, RequestStore requests, RequeueService requeue,
                              SettlementService settlement, UserRequestService userRequests, ShelterRideService rides,
                              EventService events,
                              Clock clock, AppProperties props) {
        this.storage = storage;
        this.requests = requests;
        this.requeue = requeue;
        this.settlement = settlement;
        this.userRequests = userRequests;
        this.rides = rides;
        this.events = events;
        this.clock = clock;
        this.cfg = props.maintenance();
        this.queryLimit = props.storage().queryLimit();
    }

    public void runOnce() {
        step("lost publishes", () -> each(find(RequestStatus.PENDING, cfg.sweepAge()), events::publishRequestCreated));
        step("interrupted requeues", () -> each(find(RequestStatus.REQUEUING, cfg.settleAge()),
                r -> requeue.finishRequeue(r.getRequestId())));
        step("acceptance timeouts", this::acceptanceTimeouts);
        step("pickup timeouts", this::pickupTimeouts);
        step("overdue deliveries", this::overdueDeliveries);
        step("check-in timeouts", this::checkinTimeouts);
        step("pending settlements", () -> each(query(Map.of("indexes.releasePending", true), cfg.settleAge()),
                r -> settlement.finishRelease(r.getRequestId())));
        step("pending checkouts", () -> each(query(Map.of("indexes.checkoutPending", true), cfg.settleAge()),
                r -> userRequests.finishCheckout(r.getRequestId())));
    }

    /** 3. A volunteer who has not accepted within ACCEPT_TIMEOUT loses the task. */
    private void acceptanceTimeouts() {
        Instant cutoff = now().minus(cfg.acceptTimeout());
        each(find(RequestStatus.MATCHED, cfg.acceptTimeout()), r -> {
            if (r.getMode() != FulfilmentMode.DIRECT && before(r.getMatchedAt(), cutoff)) {
                unassign(r, RequestStatus.MATCHED);
            }
        });
    }

    /** 4. Accepted, but nothing picked up (or trip not started) within PICKUP_TIMEOUT: abandoned. */
    private void pickupTimeouts() {
        Instant cutoff = now().minus(cfg.pickupTimeout());
        each(find(RequestStatus.ACCEPTED, cfg.pickupTimeout()), r -> {
            if (before(r.getAcceptedAt(), cutoff) && !r.anyPickedUp()) {
                unassign(r, RequestStatus.ACCEPTED);
            }
        });
    }

    /** 5. In transit for longer than DELIVERY_OVERDUE: flagged, and both sides are told once. */
    private void overdueDeliveries() {
        Instant cutoff = now().minus(cfg.deliveryOverdue());
        each(find(RequestStatus.IN_TRANSIT, cfg.deliveryOverdue()), r -> {
            if (!before(r.getInTransitAt(), cutoff)) {
                return;
            }
            Updated<EmergencyRequest> u = requests.update(r.getRequestId(), v -> {
                if (v.isOverdue() || v.getStatus() != RequestStatus.IN_TRANSIT) {
                    return Optional.empty();
                }
                v.setOverdue(true);
                return Optional.of(v);
            });
            if (u.changed()) {
                events.notify(AuthUser.USER, r.getUserId(), "OVERDUE", r.getRequestId());
                events.notify(AuthUser.VOLUNTEER, r.getAssignedVolunteerId(), "OVERDUE", r.getRequestId());
            }
        });
    }

    /**
     * 6. A shelter booking nobody checked into within CHECKIN_TIMEOUT expires; the beds go back.
     * With a ride, the clock waits until the ride has ended (the guest may still be on the way).
     */
    private void checkinTimeouts() {
        Instant cutoff = now().minus(cfg.checkinTimeout());
        each(find(RequestStatus.MATCHED, cfg.checkinTimeout()), r -> {
            if (r.getMode() != FulfilmentMode.DIRECT || !rides.checkinClockStart(r).map(s -> s.isBefore(cutoff)).orElse(false)) {
                return;
            }
            Updated<EmergencyRequest> u = requests.update(r.getRequestId(), v -> {
                if (v.getStatus() != RequestStatus.MATCHED) {
                    return Optional.empty();
                }
                v.setStatus(RequestStatus.CANCELLED);
                v.setCancelledAt(now());
                v.setReleasePending(true);
                return Optional.of(v);
            });
            settlement.finishRelease(r.getRequestId());
            if (u.changed()) {
                events.notifyParticipants(r, "BOOKING_EXPIRED");
                if (r.getRideRequestId() != null) {
                    userRequests.cancelLinked(r.getRideRequestId());
                }
            }
        });
    }

    private void unassign(EmergencyRequest r, RequestStatus from) {
        try {
            requeue.unassignAndRequeue(r.getRequestId(), r.getAssignedVolunteerId(), Set.of(from));
        } catch (ApiException e) {
            // it moved on meanwhile (accepted, picked up, cancelled): nothing to time out
        }
    }

    /**
     * Requests in a status whose last write is older than {@code olderThan}. The write time is at
     * least the transition time, so this is a superset; callers check the exact timestamps.
     */
    private List<EmergencyRequest> find(RequestStatus status, Duration olderThan) {
        return query(Map.of("indexes.status", status.name()), olderThan);
    }

    private List<EmergencyRequest> query(Map<String, Object> extra, Duration olderThan) {
        Map<String, Object> filter = new LinkedHashMap<>(extra);
        filter.put("indexes.collection", RequestStore.COLLECTION);
        filter.put("updatedAt", Map.of("$lt", now().minus(olderThan).toString()));
        return storage.query(filter, queryLimit, EmergencyRequest.class).docs().stream().map(Stored::value).toList();
    }

    /** One failing request never stops the others. */
    private static void each(List<EmergencyRequest> found, Consumer<EmergencyRequest> action) {
        for (EmergencyRequest r : found) {
            try {
                action.accept(r);
            } catch (RuntimeException e) {
                log.warn("maintenance on {} failed: {}", r.getRequestId(), e.getMessage());
            }
        }
    }

    /** One failing step (e.g. storage down) never stops the others. */
    private static void step(String name, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            log.warn("maintenance step '{}' failed: {}", name, e.getMessage());
        }
    }

    private static boolean before(Instant t, Instant cutoff) {
        return t != null && t.isBefore(cutoff);
    }

    private Instant now() {
        return Times.now(clock);
    }
}
