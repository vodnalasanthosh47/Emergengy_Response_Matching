package com.spe.request.flows;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures;
import com.spe.request.support.Fixtures.Account;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Q15 GET /handovers: an organisation's pending pickups and shelter bookings. */
class HandoverListTest extends EndToEndTest {

    static final String SHELTER = """
            {"type":"SHELTER","quantityRequired":2,"measuringMetric":"beds","lat":12.97,"lng":77.59}""";

    @Test
    void listsPickupsAndBookingsOfTheCallerOnly() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation(), other = fx.organisation();
        String tank = fx.resource(org, "WATER", 50);
        String hall = fx.resource(org, "SHELTER", 10);
        String elsewhere = fx.resource(other, "WATER", 50);

        String delivery = createRequest(user, water(20));
        fx.match(delivery, volunteer, 20, Map.of(tank, 15.0, elsewhere, 5.0));
        String booking = createRequest(user, SHELTER);
        fx.match(booking, null, 0, Map.of(hall, 2.0));

        getAs(org, "/handovers").andExpect(status().isOk())
                .andExpect(jsonPath("$.handovers.length()").value(2))
                .andExpect(jsonPath("$.partial").value(false))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'PICKUP')].request_id").value(delivery))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'PICKUP')].resource_id").value(tank))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'PICKUP')].quantity").value(15.0))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'PICKUP')].ready").value(false)) // not accepted yet
                .andExpect(jsonPath("$.handovers[?(@.kind == 'PICKUP' && @.volunteer != null)]").isEmpty()) // not who, yet
                .andExpect(jsonPath("$.handovers[?(@.kind == 'CHECKIN')].request_id").value(booking))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'CHECKIN')].ready").value(true))
                .andExpect(jsonPath("$.handovers[?(@.kind == 'CHECKIN')].expiresAt").exists())
                .andExpect(jsonPath("$..pickup_otp").doesNotExist())
                .andExpect(jsonPath("$..delivery_otp").doesNotExist());
        getAs(other, "/handovers").andExpect(jsonPath("$.handovers.length()").value(1))
                .andExpect(jsonPath("$.handovers[0].resource_id").value(elsewhere));
    }

    @Test
    void handedOverOrCancelledRequestsDropOff() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String tank = fx.resource(org, "WATER", 50);
        String id = createRequest(user, water(10));
        fx.match(id, volunteer, 10, Map.of(tank, 10.0));
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        getAs(org, "/handovers").andExpect(jsonPath("$.handovers[0].ready").value(true))
                .andExpect(jsonPath("$.handovers[0].volunteer.name").value("Ravi")); // accepted: now named

        postAs(org, "/requests/" + id + "/pickup", "{\"resource_id\":\"%s\",\"pickup_otp\":\"%s\"}"
                .formatted(tank, Fixtures.PICKUP_OTP)).andExpect(status().isOk());
        getAs(org, "/handovers").andExpect(jsonPath("$.handovers.length()").value(0));

        String cancelled = createRequest(user, water(5));
        fx.match(cancelled, fx.volunteer(40), 5, Map.of(tank, 5.0));
        postAs(user, "/requests/" + cancelled + "/cancel", null).andExpect(status().isOk());
        getAs(org, "/handovers").andExpect(jsonPath("$.handovers.length()").value(0));
    }

    @Test
    void onlyOrganisations() throws Exception {
        getAs(fx.user(), "/handovers").andExpect(status().isForbidden());
        getAs(fx.volunteer(10), "/handovers").andExpect(status().isForbidden());
    }
}
