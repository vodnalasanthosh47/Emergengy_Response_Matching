package com.spe.matching.services.matching;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.matching.models.Location;
import com.spe.matching.models.ReportedLocation;
import com.spe.matching.models.enums.RequestType;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.Allocation;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.models.storage.Stored;
import com.spe.matching.repository.TestProps;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The pure matching rules, on plain lists. Places are given as km east of the user. */
class MatchingAlgorithmTest {

    static final Location USER = new Location(12.9716, 77.5946, "tdr1w");
    static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");

    final MatchingAlgorithm algo = new MatchingAlgorithm(TestProps.defaults());

    static Location east(double km) {
        return new Location(USER.lat(), USER.lng() + km / 108.4, "tdr1w");
    }

    static Stored<Resource> resource(String id, double qty, double km, boolean mobile) {
        Resource r = new Resource();
        r.setQuantityAvailable(qty);
        r.setLocation(east(km));
        r.setMobile(mobile);
        return new Stored<>(id, r, 1, NOW);
    }

    static Stored<Volunteer> volunteer(String id, double km) {
        Volunteer v = new Volunteer();
        v.setLocation(east(km));
        v.setTotalCapacity(50);
        v.setCurrentCapacity(50);
        return new Stored<>(id, v, 1, NOW);
    }

    static EmergencyRequest request(RequestType type, double qty) {
        EmergencyRequest r = new EmergencyRequest();
        r.setRequestId("request:ab12cd34:q1");
        r.setType(type);
        r.setQuantityRequired(qty);
        r.setLocation(USER);
        return r;
    }

    static List<String> ids(List<Allocation> allocations) {
        return allocations.stream().map(Allocation::getResourceId).toList();
    }

    @Test
    void ranksNearestFirstAndDropsStationaryResourcesFromTheOuterRing() {
        List<Stored<Resource>> ranked = algo.rankResources(USER,
                List.of(resource("r:3km", 10, 3, false), resource("r:1km", 10, 1, false)),
                List.of(resource("r:truck", 10, 8, true), resource("r:depot", 10, 7, false)));
        assertThat(ranked).extracting(Stored::key).containsExactly("r:1km", "r:3km", "r:truck");
    }

    @Test
    void deliveryTakesNearestFirstUntilCovered() {
        List<Stored<Resource>> ranked = List.of(resource("a", 20, 1, false), resource("b", 15, 2, false), resource("c", 100, 3, false));
        List<Allocation> plan = algo.allocate(request(RequestType.WATER, 30), ranked).orElseThrow();
        assertThat(ids(plan)).containsExactly("a", "b");
        assertThat(plan).extracting(Allocation::getQuantity).containsExactly(20.0, 10.0);
        assertThat(plan).allMatch(a -> a.getPickedUpAt() == null);
    }

    @Test
    void deliveryFailsWhenThreePickupsAreNotEnough() {
        List<Stored<Resource>> ranked = List.of(resource("a", 10, 1, false), resource("b", 10, 2, false),
                resource("c", 10, 3, false), resource("d", 10, 4, false));
        assertThat(algo.allocate(request(RequestType.WATER, 35), ranked)).isEmpty();
        assertThat(algo.allocate(request(RequestType.WATER, 30), ranked)).isPresent();
    }

    @Test
    void fractionalQuantitiesDoNotDrift() {
        List<Stored<Resource>> ranked = List.of(resource("a", 0.1, 1, false), resource("b", 0.2, 2, false));
        List<Allocation> plan = algo.allocate(request(RequestType.WATER, 0.3), ranked).orElseThrow();
        assertThat(plan).extracting(Allocation::getQuantity).containsExactly(0.1, 0.2);
    }

    @Test
    void shelterNeedsOnePlaceWithEnoughBeds() {
        List<Stored<Resource>> ranked = List.of(resource("small", 2, 1, false), resource("hall", 10, 5, false));
        assertThat(ids(algo.allocate(request(RequestType.SHELTER, 4), ranked).orElseThrow())).containsExactly("hall");
        assertThat(algo.allocate(request(RequestType.SHELTER, 11), ranked)).isEmpty();
    }

    @Test
    void picksTheClosestVolunteerToTheAnchor() {
        Location anchor = east(5);
        List<Stored<Volunteer>> vols = List.of(volunteer("v:user", 0), volunteer("v:anchor", 5.5));
        assertThat(algo.chooseVolunteer(request(RequestType.WATER, 10), anchor, vols, NOW))
                .get().extracting(Stored::key).isEqualTo("v:anchor");
    }

    /** A recent report counts over the base; an old one means the volunteer is skipped. */
    @Test
    void usesFreshReportsAndSkipsStaleOnes() {
        Stored<Volunteer> moved = volunteer("v:moved", 20);
        moved.value().setCurrentLocation(new ReportedLocation(USER.lat(), USER.lng(), "tdr1w", NOW.minusSeconds(60)));
        Stored<Volunteer> stale = volunteer("v:stale", 0);
        stale.value().setCurrentLocation(new ReportedLocation(USER.lat(), USER.lng(), "tdr1w", NOW.minusSeconds(16 * 60)));
        Stored<Volunteer> base = volunteer("v:base", 2);

        assertThat(algo.chooseVolunteer(request(RequestType.WATER, 10), USER, List.of(stale, base, moved), NOW))
                .get().extracting(Stored::key).isEqualTo("v:moved");
    }

    @Test
    void transportOnlyTakesIdleDrivers() {
        Stored<Volunteer> busy = volunteer("v:busy", 0);
        busy.value().setCurrentCapacity(30);
        Stored<Volunteer> idle = volunteer("v:idle", 3);
        assertThat(algo.chooseVolunteer(request(RequestType.TRANSPORT, 2), USER, List.of(busy, idle), NOW))
                .get().extracting(Stored::key).isEqualTo("v:idle");
        assertThat(algo.chooseVolunteer(request(RequestType.TRANSPORT, 2), USER, List.of(busy), NOW)).isEmpty();
    }

    @Test
    void loadFollowsTheType() {
        assertThat(algo.deliveryLoad(request(RequestType.WATER, 12.5))).isEqualTo(12.5);
        assertThat(algo.deliveryLoad(request(RequestType.MEDICINE, 33))).isEqualTo(3.3);
    }
}
