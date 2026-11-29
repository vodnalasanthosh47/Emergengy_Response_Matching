package com.spe.matching.services.matching;

import com.spe.matching.config.AppProperties;
import com.spe.matching.models.Location;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.Allocation;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Stored;
import com.spe.matching.services.domain.Distance;
import com.spe.matching.services.domain.Numbers;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * The matching algorithm itself (M4–M6): given the candidates found near a request, decide what
 * to take from where and who carries it. Pure decisions only, no storage or messaging, so every
 * rule here can be tested on plain lists.
 *
 * <p>Example: a user asks for 30 L of water. Nearby are a warehouse 2 km away with
 * 20 L, a water truck 9 km away with 50 L and a depot 4 km away with 15 L. Ranked nearest first,
 * the plan takes 20 L from the warehouse and 10 L from the depot; the truck is not needed. The
 * volunteer chosen is the one closest to the warehouse (the first pickup) who can carry 30 kg.
 */
@Component
public class MatchingAlgorithm {

    private final int maxAllocations;
    private final Duration locationStale;

    public MatchingAlgorithm(AppProperties props) {
        this.maxAllocations = props.matching().maxAllocations();
        this.locationStale = props.matching().locationStale();
    }

    /**
     * M4 ranking: every resource from the inner search area, plus mobile ones (trucks) from the
     * ring around it, since they can drive in; nearest to the request first.
     */
    public List<Stored<Resource>> rankResources(Location target, List<Stored<Resource>> near, List<Stored<Resource>> far) {
        return Stream.concat(near.stream(), far.stream().filter(d -> d.value().isMobile()))
                .filter(d -> d.value().getLocation() != null)
                .sorted(Comparator.comparingDouble(d -> Distance.km(target, d.value().getLocation())))
                .toList();
    }

    /**
     * M5: which resources supply the request, or empty if the stock nearby is not enough.
     * <ul>
     *   <li>DIRECT (shelter): one place must take the whole party, so the nearest resource with
     *       enough beds wins.</li>
     *   <li>DELIVERY: nearest first, take what each has until the quantity is covered, using at
     *       most maxAllocations resources (a volunteer cannot do a dozen pickups).</li>
     * </ul>
     */
    public Optional<List<Allocation>> allocate(EmergencyRequest req, List<Stored<Resource>> ranked) {
        double needed = req.getQuantityRequired();
        if (req.getType().mode() == FulfilmentMode.DIRECT) {
            return ranked.stream()
                    .filter(d -> d.value().getQuantityAvailable() >= needed)
                    .findFirst()
                    .map(d -> List.of(allocation(d.key(), needed)));
        }

        List<Allocation> allocations = new ArrayList<>();
        double remaining = needed;
        for (Stored<Resource> d : ranked) {
            if (allocations.size() == maxAllocations || remaining <= 0) {
                break;
            }
            double take = Numbers.round3(Math.min(d.value().getQuantityAvailable(), remaining));
            if (take <= 0) {
                continue;
            }
            allocations.add(allocation(d.key(), take));
            remaining = Numbers.round3(remaining - take);
        }
        return remaining <= 0 ? Optional.of(allocations) : Optional.empty();
    }

    /** DELIVERY: the kilograms the volunteer carries (quantity × the type's load per unit). */
    public double deliveryLoad(EmergencyRequest req) {
        return Numbers.round3(req.getQuantityRequired() * req.getType().loadPerUnit());
    }

    /**
     * Where the volunteer must go first, which is where we look for one: the first pickup for a
     * delivery (the resource nearest the user), the user for a transport.
     */
    public Location volunteerAnchor(EmergencyRequest req, List<Allocation> allocations, Map<String, Resource> resources) {
        if (req.getType().mode() == FulfilmentMode.DELIVERY) {
            return resources.get(allocations.getFirst().getResourceId()).getLocation();
        }
        return req.getLocation();
    }

    /**
     * M6: the closest suitable volunteer to {@code anchor}, or empty. Storage already filtered on
     * availability and capacity or seats; this skips volunteers who
     * <ul>
     *   <li>already turned this request down,</li>
     *   <li>have not reported their position for locationStale (probably offline),</li>
     *   <li>for a transport, are in the middle of another task (it needs the whole vehicle).</li>
     * </ul>
     */
    public Optional<Stored<Volunteer>> chooseVolunteer(EmergencyRequest req, Location anchor,
                                                       List<Stored<Volunteer>> candidates, Instant now) {
        Instant staleBefore = now.minus(locationStale);
        return candidates.stream()
                .filter(d -> !req.getRejectedVolunteerIds().contains(d.key()))
                .filter(d -> !isStale(d.value(), staleBefore))
                .filter(d -> req.getType().mode() != FulfilmentMode.SERVICE || isIdle(d.value()))
                .filter(d -> d.value().position() != null)
                .min(Comparator.comparingDouble(d -> Distance.km(anchor, d.value().position())));
    }

    /** A volunteer who never reported is matched from their base; one whose report is old is skipped. */
    private static boolean isStale(Volunteer v, Instant staleBefore) {
        return v.getCurrentLocation() != null
                && (v.getCurrentLocation().reportedAt() == null || v.getCurrentLocation().reportedAt().isBefore(staleBefore));
    }

    private static boolean isIdle(Volunteer v) {
        return v.getCurrentCapacity() >= v.getTotalCapacity() && v.getActiveRequestIds().isEmpty();
    }

    private static Allocation allocation(String resourceId, double quantity) {
        Allocation a = new Allocation();
        a.setResourceId(resourceId);
        a.setQuantity(quantity);
        return a;
    }
}
