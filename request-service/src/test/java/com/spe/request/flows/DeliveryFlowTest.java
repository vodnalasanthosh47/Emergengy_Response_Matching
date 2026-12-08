package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures;
import com.spe.request.support.Fixtures.Account;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Q4 pickup and Q6 deliver for a DELIVERY collected from two organisations. */
class DeliveryFlowTest extends EndToEndTest {

    Account user, volunteer, org1, org2;
    String res1, res2, id;

    @BeforeEach
    void accepted() throws Exception {
        user = fx.user();
        volunteer = fx.volunteer(40);
        org1 = fx.organisation();
        org2 = fx.organisation();
        res1 = fx.resource(org1, "WATER", 10);
        res2 = fx.resource(org2, "WATER", 30);
        id = createRequest(user, water(25));
        fx.match(id, volunteer, 25, Map.of(res1, 10.0, res2, 15.0));
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        BROKER.reset();
    }

    ResultActions pickup(Account org, String resource, String otp) throws Exception {
        return postAs(org, "/requests/" + id + "/pickup", "{\"resource_id\":\"%s\",\"pickup_otp\":\"%s\"}".formatted(resource, otp));
    }

    ResultActions deliver(String otp) throws Exception {
        return postAs(volunteer, "/requests/" + id + "/deliver", "{\"delivery_otp\":\"" + otp + "\"}");
    }

    String deliveryOtp() {
        return (String) stored(id).get("delivery_otp");
    }

    @Test
    void happyPath() throws Exception {
        pickup(org1, res1, Fixtures.PICKUP_OTP).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        pickup(org2, res2, Fixtures.PICKUP_OTP).andExpect(jsonPath("$.status").value("IN_TRANSIT"));

        // handed over: still deducted, the reservation itself is gone
        assertThat(stored(res1)).containsEntry("quantityAvailable", 0.0).containsEntry("reservations", Map.of());
        assertThat(stored(res2)).containsEntry("quantityAvailable", 15.0).containsEntry("reservations", Map.of());
        assertThat(BROKER.notified("PICKUP_CONFIRMED")).hasSize(2);
        assertThat(BROKER.notified("EN_ROUTE")).containsExactly("notify.user." + user.id());

        deliver("000000").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Invalid OTP."));
        deliver(deliveryOtp()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(stored(id)).containsEntry("status", "COMPLETED").containsEntry("releasePending", false)
                .containsEntry("otpFailures", 0);
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0).containsEntry("successfulRuns", 1)
                .containsEntry("active_request_ids", List.of());
        assertThat(BROKER.notified("COMPLETED")).containsExactly("notify.user." + user.id());

        deliver(deliveryOtp()).andExpect(status().isOk()); // retry: no second credit
        assertThat(stored(volunteer.id())).containsEntry("successfulRuns", 1);
    }

    @Test
    void pickupChecks() throws Exception {
        pickup(org2, res1, Fixtures.PICKUP_OTP).andExpect(status().isForbidden()); // not org2's resource
        pickup(org1, fx.resource(org1, "WATER", 5), Fixtures.PICKUP_OTP).andExpect(status().isNotFound());
        pickup(org1, res1, "999999").andExpect(status().isBadRequest());
        assertThat(stored(id)).containsEntry("otpFailures", 1);
        deliver(deliveryOtp()).andExpect(status().isConflict()); // nothing picked up yet
    }

    @Test
    void noPickupBeforeTheVolunteerAccepts() throws Exception {
        fx.patch(id, Map.of("status", "MATCHED"));
        pickup(org1, res1, Fixtures.PICKUP_OTP).andExpect(status().isConflict());
    }

    /** Five wrong codes lock OTPs for 15 minutes, even for the right code. */
    @Test
    void otpLockout() throws Exception {
        for (int i = 0; i < 5; i++) {
            pickup(org1, res1, "111111").andExpect(status().isBadRequest());
        }
        pickup(org1, res1, Fixtures.PICKUP_OTP).andExpect(status().isTooManyRequests());
        CLOCK.advance(Duration.ofMinutes(16));
        pickup(org1, res1, Fixtures.PICKUP_OTP).andExpect(status().isOk());
    }
}
