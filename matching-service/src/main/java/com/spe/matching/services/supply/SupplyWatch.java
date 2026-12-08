package com.spe.matching.services.supply;

import com.spe.matching.config.AppProperties;
import com.spe.matching.messaging.MessagePublisher;
import com.spe.matching.messaging.Queues;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.enums.RequestStatus;
import com.spe.matching.models.enums.ResourceStatus;
import com.spe.matching.models.enums.VolunteerStatus;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Stored;
import com.spe.matching.models.storage.Updated;
import com.spe.matching.repository.StorageRepository;
import com.spe.matching.services.domain.Geohash;
import com.spe.matching.services.domain.Times;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Makes matching react to new supply instead of waiting out a request's retry delay (up to 5 min).
 * Each pass looks for stock and volunteers that changed since the last one (registered,
 * reactivated, moved, restocked, back on duty, capacity freed: any write bumps updatedAt), and
 * re-queues every waiting request that could use them, i.e. one within search reach (and of the
 * same type and medicine, for stock). Cheap: three indexed queries a pass, two when nothing waits.
 *
 * <p>Safe to run in every replica and to repeat: a request is re-queued early at most once per
 * cooldown (a version-checked write of sweptAt decides who does it), a duplicate try is dropped
 * by MatchingService unless the request is still PENDING, and a failed early try never adds a
 * second retry message (NoMatchService).
 */
@Service
public class SupplyWatch {

    private static final Logger log = LoggerFactory.getLogger(SupplyWatch.class);
    /** Storage clocks and this one may differ a little: look slightly further back, repeats are harmless. */
    private static final Duration OVERLAP = Duration.ofSeconds(2);

    private final StorageRepository storage;
    private final MessagePublisher publisher;
    private final Clock clock;
    private final int reach;
    private final int queryLimit;
    private final Duration cooldown;
    private Instant since;

    public SupplyWatch(StorageRepository storage, MessagePublisher publisher, Clock clock, AppProperties props) {
        this.storage = storage;
        this.publisher = publisher;
        this.clock = clock;
        this.reach = props.matching().maxSearchRing() + 1; // trucks count from one ring further out
        this.queryLimit = props.storage().queryLimit();
        this.cooldown = props.matching().supplyWatch().cooldown();
        this.since = Times.now(clock).minus(props.matching().supplyWatch().interval());
    }

    /** One pass. Returns how many requests were re-queued. */
    public synchronized int runOnce() {
        Instant started = Times.now(clock);
        Instant from = since.minus(OVERLAP);
        List<Stored<EmergencyRequest>> waiting = storage.query(Map.of(
                "indexes.collection", "request", "indexes.status", RequestStatus.PENDING.name()),
                queryLimit, EmergencyRequest.class).docs();
        if (waiting.isEmpty()) {
            since = started;
            return 0;
        }
        List<Resource> stock = changed("resource", ResourceStatus.AVAILABLE.name(), from, Resource.class).stream()
                .filter(r -> r.getQuantityAvailable() > 0).toList();
        List<Volunteer> volunteers = changed("volunteer", VolunteerStatus.AVAILABLE.name(), from, Volunteer.class);
        if (stock.isEmpty() && volunteers.isEmpty()) {
            since = started;
            return 0;
        }

        int requeued = 0;
        boolean deferred = false;
        for (Stored<EmergencyRequest> doc : waiting) {
            EmergencyRequest r = doc.value();
            if (r.getLocation() == null || !canUse(r, stock, volunteers)) {
                continue;
            }
            if (inCooldown(r, started)) {
                deferred = true; // re-queued moments ago: look at these changes again after the cooldown
                continue;
            }
            if (!claim(doc.key(), started)) {
                continue;
            }
            publisher.publish(Queues.REQUESTS_EXCHANGE, Queues.REQUEST_CREATED, Map.of(
                    "request_id", r.getRequestId(), "type", r.getType(), "geoCell", r.getLocation().geoCell()));
            requeued++;
        }
        // A change that a request in its cooldown could use must not be lost: keep looking back to
        // where this pass started from until every such request has had its turn.
        if (!deferred) {
            since = started;
        }
        if (requeued > 0) {
            log.info("new supply: re-queued {} waiting request(s) early", requeued);
        }
        return requeued;
    }

    private <T> List<T> changed(String collection, String status, Instant from, Class<T> type) {
        return storage.query(Map.of(
                "indexes.collection", collection,
                "indexes.status", status,
                "updatedAt", Map.of("$gt", from.toString())), queryLimit, type)
                .docs().stream().map(Stored::value).toList();
    }

    /** Could this request use any of the new supply? Stock must be its type (and medicine); any driver or courier helps. */
    private boolean canUse(EmergencyRequest r, List<Resource> stock, List<Volunteer> volunteers) {
        Set<String> area = Geohash.ring(r.getLocation().geoCell(), reach);
        FulfilmentMode mode = r.getType().mode();
        boolean usefulStock = mode != FulfilmentMode.SERVICE && stock.stream().anyMatch(s ->
                s.getType() == r.getType() && Objects.equals(s.getItem(), r.getItem())
                        && s.getLocation() != null && area.contains(s.getLocation().geoCell()));
        boolean usefulVolunteer = mode != FulfilmentMode.DIRECT && volunteers.stream().anyMatch(v -> {
            String cell = v.getCurrentLocation() != null ? v.getCurrentLocation().geoCell()
                    : v.getLocation() != null ? v.getLocation().geoCell() : null;
            return cell != null && area.contains(cell);
        });
        return usefulStock || usefulVolunteer;
    }

    private boolean inCooldown(EmergencyRequest r, Instant now) {
        return r.getSweptAt() != null && r.getSweptAt().plus(cooldown).isAfter(now);
    }

    /** Marks the request as re-queued now, unless it was within the cooldown or stopped waiting. */
    private boolean claim(String requestId, Instant now) {
        Updated<EmergencyRequest> u = storage.update(requestId, EmergencyRequest.class, r -> {
            if (r.getStatus() != RequestStatus.PENDING || inCooldown(r, now)) {
                return Optional.empty();
            }
            r.setSweptAt(now);
            return Optional.of(r);
        });
        return u.changed();
    }
}
