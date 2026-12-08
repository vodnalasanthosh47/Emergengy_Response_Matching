package com.spe.matching.flows;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.matching.messaging.Queues;
import com.spe.matching.support.MatchingFlowTest;
import com.spe.matching.support.World;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** M8 (nothing found, lost races, giving up) and resuming an interrupted match. */
class NoMatchAndRecoveryTest extends MatchingFlowTest {

    @Test
    void nothingNearbyRetriesIn30Seconds() {
        String req = world.request("WATER", 30);

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "PENDING").containsEntry("matchAttempts", 1)
                .containsEntry("allocations", List.of());
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).singleElement()
                .satisfies(m -> assertThat(m.body()).containsEntry("request_id", req));
        assertThat(BROKER.notificationCount()).isZero();
    }

    /** The third failure waits 2 min before the next try: nothing new is likely sooner. */
    @Test
    void repeatedFailuresBackOff() {
        String req = world.request("WATER", 30);
        world.patch(req, Map.of("matchAttempts", 2));

        matching.process(req);

        assertThat(world.value(req)).containsEntry("matchAttempts", 3);
        assertThat(BROKER.toQueue(Queues.RETRY_2M)).hasSize(1);
        assertThat(BROKER.notificationCount()).isZero();
    }

    /** Nothing in the first ring: the same try widens until it reaches a warehouse 12 km away. */
    @Test
    void widensWithinOneTry() {
        String req = world.request("WATER", 30);
        String warehouse = world.resource(ORG, "WATER", 100, 12, 0);
        world.volunteer("Ravi", 50, 0, 12, 0.5);

        matching.process(req);

        assertThat(status(req)).isEqualTo("MATCHED");
        assertThat(world.value(req)).containsEntry("matchAttempts", 0);
        assertThat(world.allocations(req)).extracting(a -> a.get("resource_id")).containsExactly(warehouse);
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).isEmpty();
    }

    /** Beyond the widest ring (≈45 km) nothing is offered; the request waits for the next try. */
    @Test
    void neverSearchesBeyondTheWidestRing() {
        String req = world.request("WATER", 30);
        world.resource(ORG, "WATER", 100, 60, 0);
        world.volunteer("Ravi", 50, 0, 60, 0.5);

        matching.process(req);

        assertThat(status(req)).isEqualTo("PENDING");
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).hasSize(1);
    }

    @Test
    void stockWithoutAVolunteerIsNotReserved() {
        String req = world.request("WATER", 30);
        String tank = world.resource(ORG, "WATER", 50, 1, 0);

        matching.process(req);

        assertThat(status(req)).isEqualTo("PENDING");
        assertThat(world.value(tank)).containsEntry("quantityAvailable", 50.0).containsEntry("reservations", Map.of());
    }

    @Test
    void givesUpAfterTwoHours() {
        String req = world.request("WATER", 30);
        CLOCK.advance(Duration.ofHours(2));

        matching.process(req);

        assertThat(status(req)).isEqualTo("UNFULFILLED");
        assertThat(BROKER.notified("UNFULFILLED")).containsExactly("user." + World.USER_ID);
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).isEmpty();
    }

    /**
     * Someone else took the depot's stock between planning and reserving. The warehouse,
     * already reserved, is given back and the request waits for the next attempt.
     */
    @Test
    void aLostRaceIsCompensated() {
        String req = world.request("WATER", 30);
        String warehouse = world.resource(ORG, "WATER", 20, 1, 0);
        String depot = world.resource(ORG, "WATER", 15, 0, 3);
        String ravi = world.volunteer("Ravi", 50, 0, 1, 0);
        COORD.beforePut = () -> {
            if (world.value(req).get("status").equals("MATCHING") && world.reservations(warehouse).containsKey(req)
                    && world.num(depot, "quantityAvailable") == 15.0) {
                world.patch(depot, Map.of("quantityAvailable", 2.0)); // another request got there first
            }
        };

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "PENDING").containsEntry("matchAttempts", 1)
                .containsEntry("assigned_volunteer_id", null).containsEntry("pickup_otp", null);
        assertThat(world.value(warehouse)).containsEntry("quantityAvailable", 20.0).containsEntry("reservations", Map.of());
        assertThat(world.value(ravi)).containsEntry("currentCapacity", 50.0).containsEntry("active_request_ids", List.of());
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).hasSize(1);
        assertThat(BROKER.notified("MATCHED")).isEmpty();
    }

    /** A crash after reserving the warehouse: the next delivery finishes with the recorded plan. */
    @Test
    void anInterruptedMatchIsResumedWithTheSamePlan() {
        String req = world.request("WATER", 10);
        String tank = world.resource(ORG, "WATER", 50, 1, 0);
        String ravi = world.volunteer("Ravi", 50, 0, 1, 0);
        world.patch(req, Map.of("status", "MATCHING", "assigned_volunteer_id", ravi, "volunteerLoad", 10.0,
                "pickup_otp", "112233", "allocations", List.of(Map.of("resource_id", tank, "quantity", 10.0))));
        world.patch(tank, Map.of("quantityAvailable", 40.0, "reservations", Map.of(req, 10.0)));

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "MATCHED").containsEntry("pickup_otp", "112233");
        assertThat(world.value(tank)).containsEntry("quantityAvailable", 40.0); // not taken twice
        assertThat(world.value(ravi)).containsEntry("currentCapacity", 40.0);
        assertThat(BROKER.notified("TASK_ASSIGNED")).containsExactly("volunteer." + ravi);
    }

    @Test
    void requestsThatMovedOnAreLeftAlone() {
        String tank = world.resource(ORG, "WATER", 50, 1, 0);
        world.volunteer("Ravi", 50, 0, 1, 0);
        for (String status : List.of("CANCELLED", "MATCHED", "ACCEPTED", "UNFULFILLED", "REQUEUING")) {
            String req = world.request("WATER", 10);
            world.patch(req, Map.of("status", status));
            matching.process(req);
            assertThat(status(req)).isEqualTo(status);
        }
        assertThat(world.value(tank)).containsEntry("quantityAvailable", 50.0);
        assertThat(BROKER.sent).isEmpty();
    }

    @Test
    void unknownOrForeignIdsAreIgnored() {
        String volunteer = world.volunteer("Ravi", 50, 0, 1, 0);
        matching.process("request:00000000:gone");
        matching.process(volunteer); // not a request: never read or written
        matching.process("garbage");
        assertThat(writes()).isZero();
        assertThat(COORD.requests).noneMatch(r -> r.path().contains(volunteer));
    }

    /** A shard that is down makes the search partial; matching goes on with what it found. */
    @Test
    void aPartialSearchStillMatches() {
        String req = world.request("WATER", 10);
        world.resource(ORG, "WATER", 50, 1, 0);
        world.volunteer("Ravi", 50, 0, 1, 0);
        COORD.partialQueries = true;

        matching.process(req);

        assertThat(status(req)).isEqualTo("MATCHED");
    }

    @Test
    void theStorageClientSendsTheSearchFilters() {
        String req = world.request("WATER", 30);
        world.resource(ORG, "WATER", 50, 1, 0);

        matching.process(req);

        @SuppressWarnings("unchecked")
        Map<String, Object> filter = (Map<String, Object>) COORD.requests.stream()
                .filter(r -> r.path().equals("/internal/query")).findFirst().orElseThrow().body().get("filter");
        assertThat(filter).containsEntry("indexes.collection", "resource").containsEntry("indexes.type", "WATER")
                .containsEntry("indexes.status", "AVAILABLE").containsEntry("indexes.quantityAvailable", Map.of("$gt", 0));
        assertThat((Map<String, Object>) filter.get("indexes.geoCell")).containsKey("$in");
        assertThat((List<?>) ((Map<?, ?>) filter.get("indexes.geoCell")).get("$in")).hasSize(9);
    }
}
