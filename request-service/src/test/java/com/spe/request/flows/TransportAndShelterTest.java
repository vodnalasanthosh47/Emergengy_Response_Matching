package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures;
import com.spe.request.support.Fixtures.Account;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Q5 start trip (SERVICE) and Q7 shelter check-in (DIRECT). */
class TransportAndShelterTest extends EndToEndTest {

    static final String TRANSPORT = """
            {"type":"TRANSPORT","quantityRequired":2,"measuringMetric":"seats","lat":12.97,"lng":77.59,
             "destination":{"lat":13.0,"lng":80.2}}""";
    static final String SHELTER = """
            {"type":"SHELTER","quantityRequired":2,"measuringMetric":"beds","lat":12.97,"lng":77.59}""";

    /**
     * A ride: the driver starts it with the code the passenger gives them at pickup, and ends it
     * with the passenger's delivery code. Only the passenger ever sees either code.
     */
    @Test
    void transportTrip() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40);
        String id = createRequest(user, TRANSPORT);
        fx.match(id, volunteer, 40, Map.of()); // a transport takes the volunteer's whole capacity
        String start = "/requests/" + id + "/start";
        String pickupCode = "{\"pickup_otp\":\"" + Fixtures.PICKUP_OTP + "\"}";

        getAs(user, "/requests/" + id).andExpect(jsonPath("$.pickup_otp").value(Fixtures.PICKUP_OTP));
        getAs(volunteer, "/requests/" + id).andExpect(jsonPath("$.pickup_otp").doesNotExist())
                .andExpect(jsonPath("$.delivery_otp").doesNotExist());

        postAs(volunteer, start, pickupCode).andExpect(status().isConflict()); // not accepted
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        postAs(fx.volunteer(40), start, pickupCode).andExpect(status().isForbidden());
        postAs(volunteer, start, "{}").andExpect(status().isBadRequest());
        postAs(volunteer, start, "{\"pickup_otp\":\"000000\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid OTP."));
        assertThat(stored(id)).containsEntry("status", "ACCEPTED");

        postAs(volunteer, start, pickupCode).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        postAs(volunteer, start, pickupCode).andExpect(status().isOk()); // idempotent
        assertThat(BROKER.notified("EN_ROUTE")).hasSize(1);

        String otp = (String) stored(id).get("delivery_otp");
        postAs(volunteer, "/requests/" + id + "/deliver", "{\"delivery_otp\":\"" + otp + "\"}")
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0).containsEntry("successfulRuns", 1);
    }

    /** At the shelter door the user's OTP completes the booking; the beds stay taken (consumed). */
    @Test
    void shelterCheckin() throws Exception {
        Account user = fx.user(), shelterOrg = fx.organisation();
        String shelter = fx.resource(shelterOrg, "SHELTER", 10);
        String id = createRequest(user, SHELTER);
        fx.match(id, null, 0, Map.of(shelter, 2.0));
        String otp = (String) stored(id).get("delivery_otp");
        String path = "/requests/" + id + "/checkin";

        postAs(fx.organisation(), path, "{\"delivery_otp\":\"" + otp + "\"}").andExpect(status().isForbidden());
        postAs(shelterOrg, path, "{\"delivery_otp\":\"000000\"}").andExpect(status().isBadRequest());
        postAs(shelterOrg, path, "{\"delivery_otp\":\"" + otp + "\"}").andExpect(jsonPath("$.status").value("COMPLETED"));
        postAs(shelterOrg, path, "{\"delivery_otp\":\"" + otp + "\"}").andExpect(status().isOk()); // retry

        assertThat(stored(shelter)).containsEntry("quantityAvailable", 8.0).containsEntry("reservations", Map.of());
        assertThat(stored(id)).containsEntry("releasePending", false);
    }

    /** Leaving the shelter gives the beds back, once, and tells the shelter. */
    @Test
    void checkoutGivesTheBedsBack() throws Exception {
        Account user = fx.user(), shelterOrg = fx.organisation();
        String shelter = fx.resource(shelterOrg, "SHELTER", 2);
        String id = createRequest(user, SHELTER);
        fx.match(id, null, 0, Map.of(shelter, 2.0));
        String checkout = "/requests/" + id + "/checkout";

        getAs(user, "/requests/" + id).andExpect(jsonPath("$.shelter.resource_id").value(shelter))
                .andExpect(jsonPath("$.shelter.location.geoCell").value("tdr1w")); // where the bed is held
        postAs(user, checkout, null).andExpect(status().isConflict()); // not checked in yet
        String otp = (String) stored(id).get("delivery_otp");
        postAs(shelterOrg, "/requests/" + id + "/checkin", "{\"delivery_otp\":\"" + otp + "\"}");
        assertThat(stored(shelter)).containsEntry("quantityAvailable", 0.0).containsEntry("status", "DEPLETED")
                .containsEntry("occupants", Map.of(id, 2.0));

        postAs(fx.user(), checkout, null).andExpect(status().isForbidden());
        postAs(fx.organisation(), checkout, null).andExpect(status().isForbidden()); // not their shelter
        BROKER.sent.clear();
        postAs(user, checkout, null).andExpect(jsonPath("$.status").value("COMPLETED"));
        postAs(user, checkout, null).andExpect(status().isOk()); // a retry gives nothing back twice

        assertThat(stored(shelter)).containsEntry("quantityAvailable", 2.0).containsEntry("status", "AVAILABLE")
                .containsEntry("occupants", Map.of());
        assertThat(stored(id)).containsEntry("checkoutPending", false).containsKey("checkedOutAt");
        assertThat(BROKER.notified("GUEST_CHECKED_OUT")).containsExactly("notify.organisation." + shelterOrg.id());
    }

    /** A guest left without saying so: the shelter sees them among its guests and checks them out. */
    @Test
    void theShelterCanCheckOutAGuestWhoLeft() throws Exception {
        Account user = fx.user(), shelterOrg = fx.organisation();
        fx.patch(user.id(), Map.of("name", "Asha Rao", "contact", "+91 90000 00001"));
        String shelter = fx.resource(shelterOrg, "SHELTER", 5);
        String id = createRequest(user, SHELTER);
        fx.match(id, null, 0, Map.of(shelter, 2.0));
        String otp = (String) stored(id).get("delivery_otp");
        postAs(shelterOrg, "/requests/" + id + "/checkin", "{\"delivery_otp\":\"" + otp + "\"}");

        getAs(shelterOrg, "/handovers/guests").andExpect(jsonPath("$.guests[0].request_id").value(id))
                .andExpect(jsonPath("$.guests[0].resource_id").value(shelter))
                .andExpect(jsonPath("$.guests[0].beds").value(2.0))
                .andExpect(jsonPath("$.guests[0].guest.name").value("Asha Rao"));
        getAs(fx.organisation(), "/handovers/guests").andExpect(jsonPath("$.guests").isEmpty());
        getAs(user, "/handovers/guests").andExpect(status().isForbidden());

        BROKER.sent.clear();
        postAs(shelterOrg, "/requests/" + id + "/checkout", null).andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(stored(shelter)).containsEntry("quantityAvailable", 5.0).containsEntry("occupants", Map.of());
        assertThat(stored(id)).containsKey("checkedOutAt");
        assertThat(BROKER.notified("CHECKED_OUT_BY_SHELTER")).containsExactly("notify.user." + user.id());
        getAs(shelterOrg, "/handovers/guests").andExpect(jsonPath("$.guests").isEmpty());
    }

    @Test
    void onlyShelterStaysCanBeCheckedOutOf() throws Exception {
        Account user = fx.user();
        String id = createRequest(user, TRANSPORT);
        fx.patch(id, Map.of("status", "COMPLETED"));
        postAs(user, "/requests/" + id + "/checkout", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Only a shelter stay you have checked in to can be ended."));
    }

    @Test
    void checkinIsForSheltersOnly() throws Exception {
        Account org = fx.organisation();
        String id = createRequest(fx.user(), water(5));
        fx.match(id, fx.volunteer(10), 5, Map.of(fx.resource(org, "WATER", 5), 5.0));
        postAs(org, "/requests/" + id + "/checkin", "{\"delivery_otp\":\"1\"}").andExpect(status().isConflict());
    }
}
