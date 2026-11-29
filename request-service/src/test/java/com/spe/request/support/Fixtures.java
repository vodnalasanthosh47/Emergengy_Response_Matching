package com.spe.request.support;

import com.spe.request.repository.FakeCoordinator;
import com.spe.request.repository.IndexBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Puts records straight into the fake storage: accounts, resources, and the effect of the Matching
 * Service (reserve stock and capacity, mark the request MATCHED). Indexes are rebuilt on every
 * change, so queries see the records as a real write would leave them.
 */
public class Fixtures {

    public static final String PICKUP_OTP = "246810";

    private final FakeCoordinator coord;
    private final MovableClock clock;
    private final IndexBuilder indexes = new IndexBuilder();

    public Fixtures(FakeCoordinator coord, MovableClock clock) {
        this.coord = coord;
        this.clock = clock;
    }

    /** A logged-in account: its record (tokenVersion 1) and a token for it. */
    public record Account(String id, String role) {
        public String bearer() {
            return TestTokens.bearer(id, role);
        }
    }

    public Account user() {
        return account("user", "user_id", Map.of());
    }

    public Account organisation() {
        return account("organisation", "org_id", Map.of());
    }

    public Account volunteer(double capacity) {
        return account("volunteer", "volunteer_id", Map.of("totalCapacity", capacity, "currentCapacity", capacity,
                "available_status", "AVAILABLE", "active_request_ids", List.of(), "successfulRuns", 0,
                "name", "Ravi", "transportSeats", 3));
    }

    /** A resource of {@code org} with this much stock. */
    public String resource(Account org, String type, double quantity) {
        String id = "resource:tdr1w:" + UUID.randomUUID();
        put(id, new LinkedHashMap<>(Map.of("resource_id", id, "provider_org_id", org.id(), "type", type,
                "quantityAvailable", quantity, "totalQuantity", quantity, "reservations", Map.of(), "status", "AVAILABLE",
                "location", Map.of("lat", 12.97, "lng", 77.59, "geoCell", "tdr1w"))));
        return id;
    }

    /**
     * What the Matching Service does on a match: reserve each resource quantity and the volunteer's
     * load, then record the allocations on the request as MATCHED.
     */
    public void match(String requestId, Account volunteer, double load, Map<String, Double> allocations) {
        List<Map<String, Object>> allocs = new ArrayList<>();
        allocations.forEach((resourceId, qty) -> {
            Map<String, Object> r = value(resourceId);
            Map<String, Object> reservations = new LinkedHashMap<>(asMap(r.get("reservations")));
            reservations.put(requestId, qty);
            double left = num(r.get("quantityAvailable")) - qty;
            patch(resourceId, Map.of("reservations", reservations, "quantityAvailable", left,
                    "status", left > 0 ? "AVAILABLE" : "DEPLETED"));
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("resource_id", resourceId);
            a.put("quantity", qty);
            a.put("pickedUpAt", null);
            allocs.add(a);
        });
        Map<String, Object> request = new LinkedHashMap<>(Map.of("status", "MATCHED", "allocations", allocs,
                "volunteerLoad", load, "matchedAt", clock.instant().toString()));
        if (volunteer != null) {
            Map<String, Object> v = value(volunteer.id());
            List<Object> active = new ArrayList<>((List<?>) v.get("active_request_ids"));
            active.add(requestId);
            double cap = num(v.get("currentCapacity")) - load;
            patch(volunteer.id(), Map.of("active_request_ids", active, "currentCapacity", cap,
                    "available_status", cap > 0 ? "AVAILABLE" : "OCCUPIED"));
            request.put("assigned_volunteer_id", volunteer.id());
            request.put("pickup_otp", PICKUP_OTP);
        }
        patch(requestId, request);
    }

    /** Changes stored fields as another service's write would: a new version, rebuilt indexes. */
    public void patch(String key, Map<String, Object> fields) {
        Map<String, Object> v = new LinkedHashMap<>(value(key));
        v.putAll(fields);
        put(key, v);
    }

    public Map<String, Object> value(String key) {
        return coord.docs.get(key).value();
    }

    public static double num(Object o) {
        return ((Number) o).doubleValue();
    }

    private Account account(String role, String idField, Map<String, Object> extra) {
        String uuid = UUID.randomUUID().toString();
        String id = role.equals("organisation") ? "organisation:tdr1w:" + uuid : role + ":" + uuid.substring(0, 8) + ":" + uuid;
        Map<String, Object> v = new LinkedHashMap<>(extra);
        v.put(idField, id);
        v.put("tokenVersion", 1);
        put(id, v);
        return new Account(id, role);
    }

    private void put(String key, Map<String, Object> value) {
        long version = coord.docs.containsKey(key) ? coord.docs.get(key).version() : 0;
        coord.docs.put(key, new FakeCoordinator.Doc(version + 1, value, indexes.build(key, value), clock.instant()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o == null ? Map.of() : (Map<String, Object>) o;
    }
}
