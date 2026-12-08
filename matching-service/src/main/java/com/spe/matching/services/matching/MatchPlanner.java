package com.spe.matching.services.matching;

import com.spe.matching.config.AppProperties;
import com.spe.matching.models.Location;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.Allocation;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Stored;
import com.spe.matching.services.domain.Times;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Builds a match plan for a request (M3 buildPlan), by fulfilment mode:
 * <ul>
 *   <li>DELIVERY: resources for the quantity, then a volunteer near the first pickup;</li>
 *   <li>DIRECT: one shelter with enough beds, no volunteer;</li>
 *   <li>SERVICE: an idle volunteer near the user with enough seats, who takes on their whole capacity.</li>
 * </ul>
 * Searching is two-phase because the volunteer search depends on where the goods are. Each try
 * starts with the cells next to the user and widens one ring at a time up to the widest area, so
 * help nearby is always preferred and help further away is found in the same try, not minutes later.
 */
@Service
public class MatchPlanner {

    private final CandidateSearch search;
    private final MatchingAlgorithm algorithm;
    private final Clock clock;
    private final int maxRing;

    public MatchPlanner(CandidateSearch search, MatchingAlgorithm algorithm, Clock clock, AppProperties props) {
        this.search = search;
        this.algorithm = algorithm;
        this.clock = clock;
        this.maxRing = props.matching().maxSearchRing();
    }

    /** The plan from the nearest area that has one, or empty if nothing suitable is in reach right now. */
    public Optional<MatchPlan> build(EmergencyRequest req) {
        for (int ring = 1; ring <= maxRing; ring++) {
            Optional<MatchPlan> plan = build(req, ring);
            if (plan.isPresent()) {
                return plan;
            }
        }
        return Optional.empty();
    }

    private Optional<MatchPlan> build(EmergencyRequest req, int ring) {
        FulfilmentMode mode = req.getType().mode();
        List<Allocation> allocations = List.of();
        Map<String, Resource> resources = Map.of();

        if (mode != FulfilmentMode.SERVICE) {
            CandidateSearch.NearbyResources found = search.resources(req, ring);
            List<Stored<Resource>> ranked = algorithm.rankResources(req.getLocation(), found.near(), found.far());
            Optional<List<Allocation>> chosen = algorithm.allocate(req, ranked);
            if (chosen.isEmpty()) {
                return Optional.empty();
            }
            allocations = chosen.get();
            resources = ranked.stream().collect(Collectors.toMap(Stored::key, Stored::value, (a, b) -> a));
        }
        if (mode == FulfilmentMode.DIRECT) {
            return Optional.of(new MatchPlan(allocations, null, 0));
        }

        Location anchor = algorithm.volunteerAnchor(req, allocations, resources);
        double load = mode == FulfilmentMode.DELIVERY ? algorithm.deliveryLoad(req) : 0;
        List<Stored<Volunteer>> candidates = search.volunteers(req, anchor, load, ring);
        Optional<Stored<Volunteer>> chosen = algorithm.chooseVolunteer(req, anchor, candidates, Times.now(clock));
        if (chosen.isEmpty()) {
            return Optional.empty();
        }
        Stored<Volunteer> v = chosen.get();
        // A transport takes the volunteer's whole capacity: nothing else fits while driving someone.
        double taken = mode == FulfilmentMode.DELIVERY ? load : v.value().getTotalCapacity();
        return Optional.of(new MatchPlan(allocations, v.key(), taken));
    }
}
