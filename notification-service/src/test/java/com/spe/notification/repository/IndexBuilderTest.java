package com.spe.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IndexBuilderTest {

    final IndexBuilder b = new IndexBuilder();

    static Map<String, Object> at(String cell) {
        return Map.of("lat", 12.9, "lng", 77.6, "geoCell", cell);
    }

    /** Geo-sharded collections also index their homeCell, taken from the key. */
    @Test
    void resource() {
        Map<String, Object> v = Map.of("type", "WATER", "status", "AVAILABLE", "quantityAvailable", 500,
                "provider_org_id", "organisation:tdr1w:o1", "location", at("tdr1y"), "reservations", Map.of());
        assertThat(b.build("resource:tdr1w:r1", v)).isEqualTo(Map.of(
                "collection", "resource", "homeCell", "tdr1w", "geoCell", "tdr1y", "type", "WATER",
                "status", "AVAILABLE", "quantityAvailable", 500, "provider_org_id", "organisation:tdr1w:o1"));
    }

    /** A volunteer is found where it is now (current_location), else at its base location. */
    @Test
    void volunteerPrefersCurrentLocation() {
        Map<String, Object> v = new HashMap<>(Map.of("available_status", "AVAILABLE", "currentCapacity", 40,
                "transportSeats", 2, "location", at("tdr1w")));
        v.put("current_location", null);
        assertThat(b.build("volunteer:ab12cd34:v1", v)).containsEntry("geoCell", "tdr1w")
                .containsEntry("status", "AVAILABLE").containsEntry("currentCapacity", 40).doesNotContainKey("homeCell");

        v.put("current_location", at("tdr2a"));
        assertThat(b.build("volunteer:ab12cd34:v1", v)).containsEntry("geoCell", "tdr2a");
    }

    @Test
    void userOrganisationAndEmail() {
        assertThat(b.build("user:ab12cd34:u1", Map.of("name", "x", "location", at("tdr1w"))))
                .isEqualTo(Map.of("collection", "user", "geoCell", "tdr1w"));
        assertThat(b.build("organisation:tdr1w:o1", Map.of("location", at("tdr1y"))))
                .isEqualTo(Map.of("collection", "organisation", "homeCell", "tdr1w", "geoCell", "tdr1y"));
        assertThat(b.build("email:9b1c04de:9b1c04de99", Map.of("accountId", "user:a:b")))
                .isEqualTo(Map.of("collection", "email"));
    }

    /** Only scalars are indexed: missing, null and nested values are left out. */
    @Test
    void skipsMissingNullAndNested() {
        Map<String, Object> v = new HashMap<>();
        v.put("type", null);
        v.put("status", Map.of("nested", true));
        assertThat(b.build("request:ab12cd34:q1", v)).isEqualTo(Map.of("collection", "request"));
    }

    /** Requests index their owner, so a user can list their own requests. */
    @Test
    void requestIndexesItsUser() {
        Map<String, Object> v = Map.of("user_id", "user:ab12cd34:u1", "type", "WATER", "status", "PENDING",
                "releasePending", false, "location", at("tdr1w"));
        assertThat(b.build("request:ab12cd34:q1", v)).isEqualTo(Map.of("collection", "request", "geoCell", "tdr1w",
                "type", "WATER", "status", "PENDING", "releasePending", false, "user_id", "user:ab12cd34:u1"));
    }

    @Test
    void rejectsBadKeysAndUnknownCollections() {
        assertThatThrownBy(() -> b.build("nocolons", Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> b.build("widget:a:b", Map.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
