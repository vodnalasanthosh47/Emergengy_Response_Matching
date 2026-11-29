package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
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

    @Test
    void transportTrip() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40);
        String id = createRequest(user, TRANSPORT);
        fx.match(id, volunteer, 40, Map.of()); // a transport takes the volunteer's whole capacity

        postAs(volunteer, "/requests/" + id + "/start", null).andExpect(status().isConflict()); // not accepted
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        postAs(fx.volunteer(40), "/requests/" + id + "/start", null).andExpect(status().isForbidden());

        postAs(volunteer, "/requests/" + id + "/start", null).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        postAs(volunteer, "/requests/" + id + "/start", null).andExpect(status().isOk()); // idempotent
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

    @Test
    void checkinIsForSheltersOnly() throws Exception {
        Account org = fx.organisation();
        String id = createRequest(fx.user(), water(5));
        fx.match(id, fx.volunteer(10), 5, Map.of(fx.resource(org, "WATER", 5), 5.0));
        postAs(org, "/requests/" + id + "/checkin", "{\"delivery_otp\":\"1\"}").andExpect(status().isConflict());
    }
}
