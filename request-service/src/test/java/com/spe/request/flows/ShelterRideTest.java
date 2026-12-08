package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.services.maintenance.MaintenanceService;
import com.spe.request.services.rides.ShelterRideService;
import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Q17: a shelter booking with needsRide gets a linked ride to the shelter once its bed is held. */
class ShelterRideTest extends EndToEndTest {

    static final String SHELTER_WITH_RIDE = """
            {"type":"SHELTER","quantityRequired":2,"measuringMetric":"beds","lat":12.9716,"lng":77.5946,
             "place":"Koramangala, Bengaluru","needsRide":true}""";

    @Autowired ShelterRideService rides;
    @Autowired MaintenanceService maintenance;

    Account user;
    String shelter;

    /** A booking with a ride, its bed held at the shelter. */
    String heldBooking() throws Exception {
        user = fx.user();
        shelter = fx.resource(fx.organisation(), "SHELTER", 10);
        fx.patch(shelter, Map.of("location", Map.of("lat", 12.97, "lng", 77.59, "geoCell", "tdr1w", "place", "City Shelter")));
        String booking = createRequest(user, SHELTER_WITH_RIDE);
        rides.runOnce();
        assertThat(stored(booking)).containsEntry("ride_request_id", null); // no bed yet, no ride
        fx.match(booking, null, 0, Map.of(shelter, 2.0));
        BROKER.sent.clear();
        return booking;
    }

    @Test
    void aHeldBedGetsARideToTheShelterOnce() throws Exception {
        String booking = heldBooking();

        rides.runOnce();
        rides.runOnce(); // a repeat changes nothing

        String ride = (String) stored(booking).get("ride_request_id");
        assertThat(ride).startsWith("request:");
        assertThat(stored(ride)).containsEntry("type", "TRANSPORT").containsEntry("mode", "SERVICE")
                .containsEntry("status", "PENDING").containsEntry("user_id", user.id())
                .containsEntry("quantityRequired", 2.0).containsEntry("measuringMetric", "seats")
                .containsEntry("booking_request_id", booking)
                .containsEntry("destination", Map.of("lat", 12.97, "lng", 77.59, "place", "City Shelter"));
        assertThat(((Map<?, ?>) stored(ride).get("location")).get("place")).isEqualTo("Koramangala, Bengaluru");
        assertThat(BROKER.created()).containsExactly(ride);
        getAs(user, "/requests/" + booking).andExpect(jsonPath("$.ride_request_id").value(ride));
    }

    @Test
    void onlyShelterBookingsCanAskForARide() throws Exception {
        postAs(fx.user(), "/requests", water(5).replace("}", ",\"needsRide\":true}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Only shelter bookings can include a ride."));
    }

    @Test
    void cancellingTheBookingCancelsTheRide() throws Exception {
        String booking = heldBooking();
        rides.runOnce();
        String ride = (String) stored(booking).get("ride_request_id");

        postAs(user, "/requests/" + booking + "/cancel", null).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(stored(ride)).containsEntry("status", "CANCELLED");
        assertThat(stored(shelter)).containsEntry("quantityAvailable", 10.0);
    }

    /** The ride was busy being matched when the booking was cancelled: the next pass cancels it. */
    @Test
    void aRideLeftBehindIsCancelledByTheNextPass() throws Exception {
        String booking = heldBooking();
        rides.runOnce();
        String ride = (String) stored(booking).get("ride_request_id");
        fx.patch(ride, Map.of("status", "MATCHING"));
        postAs(user, "/requests/" + booking + "/cancel", null);
        assertThat(stored(ride)).containsEntry("status", "MATCHING");

        fx.patch(ride, Map.of("status", "PENDING"));
        rides.runOnce();
        assertThat(stored(ride)).containsEntry("status", "CANCELLED");
    }

    @Test
    void cancellingOnlyTheRideKeepsTheBed() throws Exception {
        String booking = heldBooking();
        rides.runOnce();
        String ride = (String) stored(booking).get("ride_request_id");

        postAs(user, "/requests/" + ride + "/cancel", null).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(stored(booking)).containsEntry("status", "MATCHED"); // they will make their own way
    }

    /** The 12-hour check-in clock waits while the guest is on the way, and starts when the ride ends. */
    @Test
    void theBookingDoesNotLapseWhileTheRideIsUnderWay() throws Exception {
        String booking = heldBooking();
        rides.runOnce();
        String ride = (String) stored(booking).get("ride_request_id");
        fx.patch(ride, Map.of("status", "IN_TRANSIT"));

        CLOCK.advance(Duration.ofHours(13));
        maintenance.runOnce();
        assertThat(stored(booking)).containsEntry("status", "MATCHED");

        fx.patch(ride, Map.of("status", "COMPLETED")); // arrived now: the clock starts here
        CLOCK.advance(Duration.ofHours(11));
        maintenance.runOnce();
        assertThat(stored(booking)).containsEntry("status", "MATCHED");

        CLOCK.advance(Duration.ofHours(2));
        maintenance.runOnce();
        assertThat(stored(booking)).containsEntry("status", "CANCELLED");
    }
}
