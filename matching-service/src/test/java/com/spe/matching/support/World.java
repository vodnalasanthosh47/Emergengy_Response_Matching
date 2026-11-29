package com.spe.matching.support;

import com.spe.matching.repository.FakeCoordinator;
import com.spe.matching.repository.IndexBuilder;
import com.spe.matching.services.domain.Geohash;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Puts records straight into the fake storage, as the other services would have written them:
 * requests (Request Service), resources and volunteers (Resource Service). Indexes are built the
 * same way a real write builds them, so the matching queries see them correctly.
 *
 * <p>Places are given as km north and east of the user, at (12.9716, 77.5946) in Bengaluru.
 */
public class World {

    public static final double USER_LAT = 12.9716;
    public static final double USER_LNG = 77.5946;
    public static final String USER_ID = "user:aaaa1111:u1";

    private static final double KM_PER_DEGREE = 111.2;

    private final FakeCoordinator coord;
    private final MovableClock clock;
    private final IndexBuilder indexes = new IndexBuilder();

    public World(FakeCoordinator coord, MovableClock clock) {
        this.coord = coord;
        this.clock = clock;
    }

    /** A new PENDING request of the user, as the Request Service creates it. */
    public String request(String type, double quantity) {
        String uuid = UUID.randomUUID().toString();
        String id = "request:" + uuid.substring(0, 8) + ":" + uuid;
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("request_id", id);
        v.put("user_id", USER_ID);
        v.put("type", type);
        v.put("mode", switch (type) {
            case "SHELTER" -> "DIRECT";
            case "TRANSPORT" -> "SERVICE";
            default -> "DELIVERY";
        });
        v.put("quantityRequired", quantity);
        v.put("location", location(0, 0));
        v.put("status", "PENDING");
        v.put("allocations", List.of());
        v.put("assigned_volunteer_id", null);
        v.put("rejected_volunteer_ids", List.of());
        v.put("matchAttempts", 0);
        v.put("matchingSince", clock.instant().toString());
        v.put("delivery_otp", "135790");
        if (type.equals("TRANSPORT")) {
            v.put("destination", Map.of("lat", 13.0, "lng", 77.6));
        }
        put(id, v);
        return id;
    }

    /** A resource {@code north}/{@code east} km from the user. */
    public String resource(String org, String type, double quantity, double north, double east, boolean mobile) {
        Map<String, Object> loc = location(north, east);
        String id = "resource:" + loc.get("geoCell") + ":" + UUID.randomUUID();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("resource_id", id);
        v.put("provider_org_id", org);
        v.put("type", type);
        v.put("is_mobile", mobile);
        v.put("location", loc);
        v.put("totalQuantity", quantity);
        v.put("quantityAvailable", quantity);
        v.put("reservations", Map.of());
        v.put("measuringMetric", "L");
        v.put("status", "AVAILABLE");
        put(id, v);
        return id;
    }

    public String resource(String org, String type, double quantity, double north, double east) {
        return resource(org, type, quantity, north, east, false);
    }

    /** An on-duty volunteer based {@code north}/{@code east} km from the user, who never reported a position. */
    public String volunteer(String name, double capacity, int seats, double north, double east) {
        String uuid = UUID.randomUUID().toString();
        String id = "volunteer:" + uuid.substring(0, 8) + ":" + uuid;
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("volunteer_id", id);
        v.put("name", name);
        v.put("contact", "+91 90000 00000");
        v.put("passwordHash", "secret-hash");
        v.put("location", location(north, east));
        v.put("totalCapacity", capacity);
        v.put("currentCapacity", capacity);
        v.put("transportSeats", seats);
        v.put("available_status", "AVAILABLE");
        v.put("active_request_ids", List.of());
        v.put("successfulRuns", 0);
        put(id, v);
        return id;
    }

    /** The volunteer's app reported this position {@code minutesAgo} minutes ago. */
    public void reported(String volunteerId, double north, double east, int minutesAgo) {
        Map<String, Object> loc = new LinkedHashMap<>(location(north, east));
        loc.put("reportedAt", clock.instant().minusSeconds(60L * minutesAgo).toString());
        patch(volunteerId, Map.of("current_location", loc));
    }

    /** Changes some fields of a record, as another service's write would. */
    public void patch(String key, Map<String, Object> changes) {
        Map<String, Object> v = new LinkedHashMap<>(value(key));
        v.putAll(changes);
        put(key, v);
    }

    public Map<String, Object> value(String key) {
        return coord.docs.get(key).value();
    }

    public long version(String key) {
        return coord.docs.get(key).version();
    }

    public double num(String key, String field) {
        return ((Number) value(key).get(field)).doubleValue();
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> allocations(String requestId) {
        return (List<Map<String, Object>>) value(requestId).get("allocations");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> reservations(String resourceId) {
        return (Map<String, Object>) value(resourceId).get("reservations");
    }

    private void put(String key, Map<String, Object> v) {
        long version = coord.docs.containsKey(key) ? coord.docs.get(key).version() : 0;
        coord.docs.put(key, new FakeCoordinator.Doc(version + 1, v, indexes.build(key, v), clock.instant()));
    }

    private static Map<String, Object> location(double north, double east) {
        double lat = USER_LAT + north / KM_PER_DEGREE;
        double lng = USER_LNG + east / (KM_PER_DEGREE * Math.cos(Math.toRadians(USER_LAT)));
        return Map.of("lat", lat, "lng", lng, "geoCell", Geohash.encode(lat, lng));
    }
}
