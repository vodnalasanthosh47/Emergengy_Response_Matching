package com.spe.matching.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.spe.matching.support.MatchingFlowTest;
import com.spe.matching.support.World;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** DIRECT (one shelter, no volunteer) and SERVICE (an idle driver with enough seats). */
class ShelterAndTransportTest extends MatchingFlowTest {

    /** A family of 4: the nearest shelter has only 2 beds, so the one further away takes them all. */
    @Test
    void shelterBooksOnePlaceForTheWholeParty() {
        String req = world.request("SHELTER", 4);
        String small = world.resource(ORG, "SHELTER", 2, 0.5, 0);
        String hall = world.resource(ORG_2, "SHELTER", 10, 2, 0);
        world.volunteer("Ravi", 50, 3, 0, 0);

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "MATCHED").containsEntry("assigned_volunteer_id", null)
                .containsEntry("pickup_otp", null).containsEntry("volunteerLoad", 0.0);
        assertThat(world.allocations(req)).extracting(a -> a.get("resource_id"), a -> a.get("quantity"))
                .containsExactly(tuple(hall, 4.0));
        assertThat(world.value(hall)).containsEntry("quantityAvailable", 6.0);
        assertThat(world.value(small)).containsEntry("quantityAvailable", 2.0);

        assertThat(BROKER.notified("BOOKING_HELD")).containsExactly("organisation." + ORG_2);
        assertThat(BROKER.payloadOf("BOOKING_HELD")).containsEntry("beds", 4.0);
        assertThat(BROKER.notified("MATCHED")).containsExactly("user." + World.USER_ID);
        assertThat(BROKER.payloadOf("MATCHED")).containsKey("shelter");
        assertThat(BROKER.notified("TASK_ASSIGNED")).isEmpty();
    }

    /**
     * 3 passengers. Asha has only 2 seats, Bala is already on a delivery; Chitra, further away,
     * is idle with 4 seats and takes on her whole capacity for the trip.
     */
    @Test
    void transportNeedsAnIdleDriverWithEnoughSeats() {
        String req = world.request("TRANSPORT", 3);
        world.volunteer("Asha", 40, 2, 0.2, 0);
        String bala = world.volunteer("Bala", 40, 4, 0.3, 0);
        world.patch(bala, Map.of("currentCapacity", 30.0, "active_request_ids", List.of("request:x:other")));
        String chitra = world.volunteer("Chitra", 40, 4, 2, 0);

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "MATCHED").containsEntry("assigned_volunteer_id", chitra)
                .containsEntry("volunteerLoad", 40.0).containsEntry("allocations", List.of());
        // the passenger's code for the driver at pickup; the driver is never sent it
        assertThat((String) world.value(req).get("pickup_otp")).matches("\\d{6}");
        assertThat(world.value(chitra)).containsEntry("currentCapacity", 0.0).containsEntry("available_status", "OCCUPIED");

        assertThat(BROKER.notified("TASK_ASSIGNED")).containsExactly("volunteer." + chitra);
        assertThat(BROKER.payloadOf("TASK_ASSIGNED")).containsEntry("seats", 3.0).containsKey("destination")
                .doesNotContainKey("pickup_otp");
        assertThat(BROKER.notified("MATCHED")).containsExactly("user." + World.USER_ID);
    }

    @Test
    void noDriverMeansRetry() {
        String req = world.request("TRANSPORT", 3);
        world.volunteer("Asha", 40, 2, 0.2, 0);

        matching.process(req);

        assertThat(world.value(req)).containsEntry("status", "PENDING").containsEntry("matchAttempts", 1);
    }
}
