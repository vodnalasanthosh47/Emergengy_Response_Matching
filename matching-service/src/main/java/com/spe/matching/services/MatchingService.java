package com.spe.matching.services;

import com.spe.matching.config.AppProperties;
import com.spe.matching.exceptions.NotFoundException;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.enums.RequestStatus;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Updated;
import com.spe.matching.repository.StorageRepository;
import com.spe.matching.services.domain.Keys;
import com.spe.matching.services.domain.Otp;
import com.spe.matching.services.domain.Times;
import com.spe.matching.services.matching.MatchPlan;
import com.spe.matching.services.matching.MatchPlanner;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Processes one request (M3), as a saga with every step safe to repeat:
 * <ol>
 *   <li>PENDING: build a plan and record it on the request (status MATCHING), so a crash later
 *       resumes with the same plan instead of reserving a second, different one;</li>
 *   <li>reserve the stock and the volunteer's capacity;</li>
 *   <li>mark the request MATCHED and tell everyone involved.</li>
 * </ol>
 * Nothing found, or a reservation lost to someone faster: compensate and retry later (M8).
 * Any other status means the message is a duplicate or out of date, and it is dropped.
 */
@Service
public class MatchingService {

    private static final Logger log = LoggerFactory.getLogger(MatchingService.class);
    private static final String REQUEST = "request";

    private final StorageRepository storage;
    private final MatchPlanner planner;
    private final ReservationService reservations;
    private final NoMatchService noMatch;
    private final MatchNotifier notifier;
    private final MatchMetrics metrics;
    private final Clock clock;
    private final int otpLength;

    public MatchingService(StorageRepository storage, MatchPlanner planner, ReservationService reservations,
                           NoMatchService noMatch, MatchNotifier notifier, MatchMetrics metrics, Clock clock,
                           AppProperties props) {
        this.storage = storage;
        this.planner = planner;
        this.reservations = reservations;
        this.noMatch = noMatch;
        this.notifier = notifier;
        this.metrics = metrics;
        this.clock = clock;
        this.otpLength = props.matching().otpLength();
    }

    public void process(String requestId) {
        if (!Keys.isKeyOf(requestId, REQUEST)) {
            log.warn("ignoring message for {}: not a request", requestId);
            return;
        }
        EmergencyRequest req;
        try {
            req = storage.get(requestId, EmergencyRequest.class).value();
        } catch (NotFoundException e) {
            log.info("request {} no longer exists", requestId);
            return;
        }

        switch (req.getStatus()) {
            case PENDING -> {
                Optional<EmergencyRequest> planned = recordPlan(req);
                if (planned.isEmpty()) {
                    return;
                }
                req = planned.get();
            }
            case MATCHING -> log.info("resuming the interrupted match of {}", requestId);
            default -> {
                log.debug("request {} is {}: nothing to do", requestId, req.getStatus());
                return;
            }
        }

        if (!reservations.reserveAll(req)) {
            noMatch.handle(requestId, RequestStatus.MATCHING);
            return;
        }
        Updated<EmergencyRequest> matched = storage.update(requestId, EmergencyRequest.class, r -> {
            if (r.getStatus() != RequestStatus.MATCHING) {
                return Optional.empty();
            }
            r.setStatus(RequestStatus.MATCHED);
            r.setMatchedAt(Times.now(clock));
            return Optional.of(r);
        });
        if (matched.changed()) {
            log.info("request {} matched", requestId);
            metrics.matched(matched.doc().value());
            notifyMatched(matched.doc().value());
        }
    }

    /**
     * Builds a plan and writes it onto the request as MATCHING. Empty if nothing was found (the
     * no-match path has run) or the request stopped being PENDING meanwhile (cancelled, or another
     * consumer got there first).
     */
    private Optional<EmergencyRequest> recordPlan(EmergencyRequest req) {
        Optional<MatchPlan> plan = planner.build(req);
        if (plan.isEmpty()) {
            noMatch.handle(req.getRequestId(), RequestStatus.PENDING);
            return Optional.empty();
        }
        MatchPlan p = plan.get();
        // Deliveries: the volunteer shows it at each organisation. Rides: the passenger gives it to the
        // driver at pickup, since no organisation is there to vouch for the handover. Shelters need none.
        String pickupOtp = req.getType().mode() != FulfilmentMode.DIRECT ? Otp.generate(otpLength) : null;
        Updated<EmergencyRequest> recorded = storage.update(req.getRequestId(), EmergencyRequest.class, r -> {
            if (r.getStatus() != RequestStatus.PENDING) {
                return Optional.empty();
            }
            r.setStatus(RequestStatus.MATCHING);
            r.setAllocations(new ArrayList<>(p.allocations()));
            r.setAssignedVolunteerId(p.volunteerId());
            r.setVolunteerLoad(p.load());
            r.setPickupOtp(pickupOtp);
            return Optional.of(r);
        });
        return recorded.changed() ? Optional.of(recorded.doc().value()) : Optional.empty();
    }

    /** The match is saved; telling people is best-effort and must not undo or repeat it. */
    private void notifyMatched(EmergencyRequest req) {
        try {
            notifier.matched(req);
        } catch (RuntimeException e) {
            log.warn("match notifications for {} not sent: {}", req.getRequestId(), e.getMessage());
        }
    }
}
