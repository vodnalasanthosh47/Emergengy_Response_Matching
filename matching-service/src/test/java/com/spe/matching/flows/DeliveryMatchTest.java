package com.spe.matching.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.spe.matching.support.MatchingFlowTest;
import com.spe.matching.support.World;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** DELIVERY: resources for the quantity, a volunteer near the first pickup, reservations, notifications. */
class DeliveryMatchTest extends MatchingFlowTest {

    /**
     * 30 L wanted. The warehouse (1 km, 20 L) and the depot (3 km, 15 L) cover it nearest first;
     * the bigger tank further away (4 km, 100 L) is not needed. Ravi, next to the warehouse, beats
     * Meena, who is closer to the user but far from the first pickup.
     */
    @Test
    void matchesNearestStockAndTheVolunteerClosestToTheFirstPickup() {
        String req = world.request("WATER", 30);
        String warehouse = world.resource(ORG, "WATER", 20, 1, 0);
        String depot = world.resource(ORG_2, "WATER", 15, 0, 3);
        String tank = world.resource(ORG, "WATER", 100, -4, 0);
        String ravi = world.volunteer("Ravi", 50, 0, 1.2, 0);
        String meena = world.volunteer("Meena", 50, 0, -0.5, -0.5);

        matching.process(req);

        assertThat(status(req)).isEqualTo("MATCHED");
        assertThat(world.value(req)).containsEntry("assigned_volunteer_id", ravi)
                .containsEntry("volunteerLoad", 30.0).containsKey("matchedAt");
        assertThat(world.allocations(req)).extracting(a -> a.get("resource_id"), a -> a.get("quantity"))
                .containsExactly(tuple(warehouse, 20.0), tuple(depot, 10.0));
        assertThat((String) world.value(req).get("pickup_otp")).matches("\\d{6}");

        // stock and capacity are taken, with the request's marker on each
        assertThat(world.value(warehouse)).containsEntry("quantityAvailable", 0.0).containsEntry("status", "DEPLETED");
        assertThat(world.reservations(warehouse)).containsEntry(req, 20.0);
        assertThat(world.value(depot)).containsEntry("quantityAvailable", 5.0).containsEntry("status", "AVAILABLE");
        assertThat(world.value(tank)).containsEntry("quantityAvailable", 100.0);
        assertThat(world.value(ravi)).containsEntry("currentCapacity", 20.0)
                .containsEntry("active_request_ids", List.of(req))
                .containsEntry("passwordHash", "secret-hash"); // fields we do not model survive
        assertThat(world.value(meena)).containsEntry("currentCapacity", 50.0);
    }

    @Test
    void tellsTheVolunteerTheOrganisationsAndTheUser() {
        String req = world.request("WATER", 30);
        world.resource(ORG, "WATER", 20, 1, 0);
        world.resource(ORG_2, "WATER", 15, 0, 3);
        String ravi = world.volunteer("Ravi", 50, 0, 1.2, 0);

        matching.process(req);

        String otp = (String) world.value(req).get("pickup_otp");
        Map<String, Object> task = BROKER.payloadOf("TASK_ASSIGNED");
        assertThat(BROKER.notified("TASK_ASSIGNED")).containsExactly("volunteer." + ravi);
        assertThat(task).containsEntry("request_id", req).containsEntry("pickup_otp", otp)
                .containsEntry("load", 30.0).containsKey("dropoff");
        assertThat((List<?>) task.get("pickups")).hasSize(2);

        assertThat(BROKER.notified("PICKUP_SCHEDULED")).containsExactlyInAnyOrder("organisation." + ORG, "organisation." + ORG_2);
        assertThat(BROKER.sent).noneMatch(s -> s.routingKey().startsWith("notify.organisation")
                && s.body().toString().contains("Ravi")); // not told who until the volunteer accepts
        assertThat(BROKER.notified("MATCHED")).containsExactly("user." + World.USER_ID);
        // The user is not told who until the volunteer accepts (the offer may still be turned down)
        assertThat(BROKER.payloadOf("MATCHED")).containsEntry("request_id", req).doesNotContainKey("volunteer");
        assertThat(BROKER.sent).noneMatch(s -> s.routingKey().startsWith("notify.organisation")
                && s.body().toString().contains(otp)); // organisations never see the pickup OTP
    }

    /** RabbitMQ delivers at least once: the same message again must change nothing. */
    @Test
    void aDuplicateMessageChangesNothing() {
        String req = world.request("WATER", 10);
        String tank = world.resource(ORG, "WATER", 50, 1, 0);
        world.volunteer("Ravi", 50, 0, 1, 0);
        matching.process(req);
        long before = writes();
        int sent = BROKER.notificationCount();

        matching.process(req);

        assertThat(writes()).isEqualTo(before);
        assertThat(BROKER.notificationCount()).isEqualTo(sent);
        assertThat(world.value(tank)).containsEntry("quantityAvailable", 40.0);
    }

    @Test
    void volunteersWhoRejectedTooSmallOrOfflineAreSkipped() {
        String req = world.request("WATER", 30);
        world.resource(ORG, "WATER", 50, 1, 0);
        String rejected = world.volunteer("Arun", 50, 0, 1, 0);
        world.volunteer("Small", 20, 0, 1, 0);           // cannot carry 30 kg
        String offline = world.volunteer("Off", 50, 0, 1, 0);
        world.reported(offline, 1, 0, 20);                // last seen 20 min ago
        String fresh = world.volunteer("Fresh", 50, 0, 3, 3);
        world.reported(fresh, 2, 0, 1);                   // reported a minute ago, 1 km from the tank
        world.patch(req, Map.of("rejected_volunteer_ids", List.of(rejected)));

        matching.process(req);

        assertThat(world.value(req)).containsEntry("assigned_volunteer_id", fresh);
    }

    @Test
    void medicineLoadIsATenthOfAKiloPerUnit() {
        String req = world.request("MEDICINE", 40);
        world.resource(ORG, "MEDICINE", 100, 1, 0);
        String v = world.volunteer("Ravi", 10, 0, 1, 0);

        matching.process(req);

        assertThat(world.value(req)).containsEntry("volunteerLoad", 4.0);
        assertThat(world.value(v)).containsEntry("currentCapacity", 6.0);
    }

    /** Paracetamol is never sent for insulin: medicine stock must be the same catalogue entry. */
    @Test
    void medicineOnlyMatchesTheSameMedicine() {
        String req = world.request("MEDICINE", 10);
        world.patch(req, Map.of("item", "insulin-glargine-100-iu-per-ml-pen"));
        String paracetamol = world.resource(ORG, "MEDICINE", 100, 0.5, 0);
        world.patch(paracetamol, Map.of("item", "paracetamol-500-mg-tablet"));
        world.volunteer("Ravi", 50, 0, 1, 0);

        matching.process(req);
        assertThat(status(req)).isEqualTo("PENDING");

        String insulin = world.resource(ORG, "MEDICINE", 20, 0.8, 0);
        world.patch(insulin, Map.of("item", "insulin-glargine-100-iu-per-ml-pen"));
        matching.process(req);

        assertThat(status(req)).isEqualTo("MATCHED");
        assertThat(world.allocations(req)).extracting(a -> a.get("resource_id")).containsExactly(insulin);
        assertThat(world.value(paracetamol)).containsEntry("quantityAvailable", 100.0);
    }

    /**
     * A truck 12 km away is outside the first search area but can drive in, so it is taken before
     * the search widens; a warehouse equally far only counts once the search reaches it.
     */
    @Test
    void mobileResourcesCountFromTheOuterRingFirst() {
        String req = world.request("WATER", 30);
        String warehouse = world.resource(ORG, "WATER", 100, 12, 0, false);
        String truck = world.resource(ORG, "WATER", 100, 12, 0.5, true);
        world.volunteer("Ravi", 50, 0, 11, 0);

        matching.process(req);

        assertThat(status(req)).isEqualTo("MATCHED");
        assertThat(world.allocations(req)).extracting(a -> a.get("resource_id")).containsExactly(truck);
        assertThat(world.value(warehouse)).containsEntry("quantityAvailable", 100.0);
    }

    /** One volunteer will not do a dozen pickups: at most 3 resources per delivery. */
    @Test
    void neverPlansMoreThanThreePickups() {
        String req = world.request("WATER", 40);
        for (int i = 1; i <= 4; i++) {
            world.resource(ORG, "WATER", 10, i * 0.5, 0);
        }
        world.volunteer("Ravi", 50, 0, 1, 0);

        matching.process(req);

        assertThat(status(req)).isEqualTo("PENDING");
        assertThat(world.value(req)).containsEntry("matchAttempts", 1);
    }

    @Test
    void inactiveOrDepletedStockIsNotOffered() {
        String req = world.request("WATER", 10);
        String off = world.resource(ORG, "WATER", 50, 0.5, 0);
        world.patch(off, Map.of("status", "INACTIVE"));
        String empty = world.resource(ORG, "WATER", 50, 0.6, 0);
        world.patch(empty, Map.of("quantityAvailable", 0.0, "status", "DEPLETED"));
        String food = world.resource(ORG, "FOOD", 50, 0.7, 0);
        world.volunteer("Ravi", 50, 0, 1, 0);

        matching.process(req);

        assertThat(status(req)).isEqualTo("PENDING");
        assertThat(world.value(food)).containsEntry("quantityAvailable", 50.0);
    }
}
