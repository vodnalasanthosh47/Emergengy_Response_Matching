package com.spe.matching.services.matching;

import com.spe.matching.config.AppProperties;
import com.spe.matching.models.Location;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.enums.ResourceStatus;
import com.spe.matching.models.enums.VolunteerStatus;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.QueryResult;
import com.spe.matching.models.storage.Stored;
import com.spe.matching.repository.StorageRepository;
import com.spe.matching.services.domain.Geohash;
import com.spe.matching.services.domain.MatchSchedule;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Finds candidates in storage with the basic filters (M4, M6 queries): right type or role,
 * available, enough stock or capacity, inside the search area. The area is a ring of geo cells
 * that widens with the request's failed attempts (MatchSchedule).
 */
@Service
public class CandidateSearch {

    /** Resources from the inner area, and from the ring just outside it (only trucks count there). */
    public record NearbyResources(List<Stored<Resource>> near, List<Stored<Resource>> far) {}

    private static final Logger log = LoggerFactory.getLogger(CandidateSearch.class);

    private final StorageRepository storage;
    private final int queryLimit;

    public CandidateSearch(StorageRepository storage, AppProperties props) {
        this.storage = storage;
        this.queryLimit = props.storage().queryLimit();
    }

    /** M4: AVAILABLE resources of the request's type with stock left, around the request. */
    public NearbyResources resources(EmergencyRequest req) {
        int k = MatchSchedule.forAttempts(req.getMatchAttempts()).ring();
        String cell = req.getLocation().geoCell();
        Set<String> inner = Geohash.ring(cell, k);
        Set<String> outer = new LinkedHashSet<>(Geohash.ring(cell, k + 1));
        outer.removeAll(inner);

        Map<String, Object> base = Map.of(
                "indexes.collection", "resource",
                "indexes.type", req.getType().name(),
                "indexes.status", ResourceStatus.AVAILABLE.name(),
                "indexes.quantityAvailable", Map.of("$gt", 0));
        List<Stored<Resource>> near = query(with(base, "indexes.geoCell", Map.of("$in", inner)), Resource.class, req, "resource");
        List<Stored<Resource>> far = query(with(base, "indexes.geoCell", Map.of("$in", outer)), Resource.class, req, "resource");
        return new NearbyResources(near, far);
    }

    /**
     * M6: AVAILABLE volunteers around {@code anchor} who can carry {@code load} kg (a delivery) or
     * seat the party (a transport).
     */
    public List<Stored<Volunteer>> volunteers(EmergencyRequest req, Location anchor, double load) {
        int k = MatchSchedule.forAttempts(req.getMatchAttempts()).ring();
        Map<String, Object> filter = new LinkedHashMap<>(Map.of(
                "indexes.collection", "volunteer",
                "indexes.status", VolunteerStatus.AVAILABLE.name(),
                "indexes.geoCell", Map.of("$in", Geohash.ring(anchor.geoCell(), k))));
        if (req.getType().mode() == FulfilmentMode.DELIVERY) {
            filter.put("indexes.currentCapacity", Map.of("$gte", load));
        } else {
            filter.put("indexes.transportSeats", Map.of("$gte", req.getQuantityRequired()));
        }
        return query(filter, Volunteer.class, req, "volunteer");
    }

    /** One scatter-gather query. A missing shard or a full page is logged, and matching goes on with what came back. */
    private <T> List<Stored<T>> query(Map<String, Object> filter, Class<T> type, EmergencyRequest req, String what) {
        QueryResult<T> res = storage.query(filter, queryLimit, type);
        if (res.partial() || res.truncated()) {
            log.warn("{} search for {} incomplete (partial={}, truncated={})",
                    what, req.getRequestId(), res.partial(), res.truncated());
        }
        return res.docs();
    }

    private static Map<String, Object> with(Map<String, Object> base, String field, Object condition) {
        Map<String, Object> filter = new LinkedHashMap<>(base);
        filter.put(field, condition);
        return filter;
    }
}
