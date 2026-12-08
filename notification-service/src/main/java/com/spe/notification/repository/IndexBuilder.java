package com.spe.notification.repository;

import com.spe.notification.models.storage.StorageKey;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Builds a record's {@code indexes} from its key and value (C3): the scalar fields queries filter
 * on. StorageRepository calls it on every write, so indexes can never drift from the value.
 * Missing or null fields are left out.
 */
@Component
public class IndexBuilder {

    /** Collections sharded by location: their routing token is the homeCell. */
    private static final Set<String> GEO_SHARDED = Set.of("resource", "organisation");

    public Map<String, Object> build(String key, Map<String, Object> value) {
        StorageKey k = StorageKey.parse(key);
        Map<String, Object> idx = new LinkedHashMap<>();
        idx.put("collection", k.collection());
        if (GEO_SHARDED.contains(k.collection())) {
            idx.put("homeCell", k.token());
        }

        switch (k.collection()) {
            case "request" -> {
                put(idx, "geoCell", at(value, "location", "geoCell"));
                put(idx, "type", value.get("type"));
                put(idx, "item", value.get("item"));
                put(idx, "status", value.get("status"));
                put(idx, "releasePending", value.get("releasePending"));
                put(idx, "checkoutPending", value.get("checkoutPending"));
                put(idx, "user_id", value.get("user_id"));
            }
            case "resource" -> {
                put(idx, "geoCell", at(value, "location", "geoCell"));
                put(idx, "type", value.get("type"));
                put(idx, "item", value.get("item"));
                put(idx, "status", value.get("status"));
                put(idx, "quantityAvailable", value.get("quantityAvailable"));
                put(idx, "provider_org_id", value.get("provider_org_id"));
            }
            case "volunteer" -> {
                Object current = at(value, "current_location", "geoCell");
                put(idx, "geoCell", current != null ? current : at(value, "location", "geoCell"));
                put(idx, "status", value.get("available_status"));
                put(idx, "currentCapacity", value.get("currentCapacity"));
                put(idx, "transportSeats", value.get("transportSeats"));
            }
            case "organisation", "user" -> put(idx, "geoCell", at(value, "location", "geoCell"));
            case "email" -> { } // claims are only ever read by key
            default -> throw new IllegalArgumentException("no index rules for collection " + k.collection());
        }
        return idx;
    }

    /** Reads a nested field, e.g. at(value, "location", "geoCell"); null if any step is missing. */
    private static Object at(Map<String, Object> value, String... path) {
        Object cur = value;
        for (String p : path) {
            if (!(cur instanceof Map<?, ?> m)) {
                return null;
            }
            cur = m.get(p);
        }
        return cur;
    }

    /** Only scalars are indexed; nulls and nested objects are skipped. */
    private static void put(Map<String, Object> idx, String field, Object v) {
        if (v instanceof String || v instanceof Number || v instanceof Boolean) {
            idx.put(field, v);
        }
    }
}
