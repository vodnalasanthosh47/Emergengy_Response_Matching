package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures;
import com.spe.request.support.Fixtures.Account;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Past handovers for organisations and past tasks for volunteers. */
class HistoryTest extends EndToEndTest {

    static final String SHELTER = """
            {"type":"SHELTER","quantityRequired":2,"measuringMetric":"beds","lat":12.97,"lng":77.59}""";

    String pickup(Account org, String id, String resource) throws Exception {
        return postAs(org, "/requests/" + id + "/pickup", "{\"resource_id\":\"%s\",\"pickup_otp\":\"%s\"}"
                .formatted(resource, Fixtures.PICKUP_OTP)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void aCompletedDeliveryShowsInBothHistoriesOnce() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String tank = fx.resource(org, "WATER", 50);
        String id = createRequest(user, water(10));
        fx.match(id, volunteer, 10, Map.of(tank, 10.0));
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        pickup(org, id, tank);
        pickup(org, id, tank); // a retry: still one handover
        String otp = (String) stored(id).get("delivery_otp");
        postAs(volunteer, "/requests/" + id + "/deliver", "{\"delivery_otp\":\"" + otp + "\"}").andExpect(status().isOk());

        getAs(org, "/handovers/history").andExpect(status().isOk())
                .andExpect(jsonPath("$.handovers.length()").value(1))
                .andExpect(jsonPath("$.handovers[0].kind").value("PICKUP"))
                .andExpect(jsonPath("$.handovers[0].request_id").value(id))
                .andExpect(jsonPath("$.handovers[0].quantity").value(10.0))
                .andExpect(jsonPath("$.handovers[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.handovers[0].volunteer.name").value("Ravi"))
                .andExpect(jsonPath("$.handovers[0].at").exists())
                .andExpect(jsonPath("$..pickup_otp").doesNotExist());
        getAs(org, "/handovers").andExpect(jsonPath("$.handovers.length()").value(0)); // no longer pending

        getAs(volunteer, "/tasks/history").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].request_id").value(id))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));
        getAs(volunteer, "/tasks").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void shelterCheckInsAreLogged() throws Exception {
        Account user = fx.user(), org = fx.organisation();
        String hall = fx.resource(org, "SHELTER", 10);
        String id = createRequest(user, SHELTER);
        fx.match(id, null, 0, Map.of(hall, 2.0));
        String otp = (String) stored(id).get("delivery_otp");
        postAs(org, "/requests/" + id + "/checkin", "{\"delivery_otp\":\"" + otp + "\"}").andExpect(status().isOk());

        getAs(org, "/handovers/history").andExpect(jsonPath("$.handovers[0].kind").value("CHECKIN"))
                .andExpect(jsonPath("$.handovers[0].quantity").value(2.0))
                .andExpect(jsonPath("$.handovers[0].volunteer").doesNotExist());
    }

    /** Only tasks the volunteer took on: a cancelled accepted task counts; an offer or a reject does not. */
    @Test
    @SuppressWarnings("unchecked")
    void onlyAcceptedTasksBecomePastTasks() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String tank = fx.resource(org, "WATER", 50);

        String accepted = createRequest(user, water(5));
        fx.match(accepted, volunteer, 5, Map.of(tank, 5.0));
        postAs(volunteer, "/requests/" + accepted + "/respond", "{\"action\":\"ACCEPT\"}");
        postAs(user, "/requests/" + accepted + "/cancel", null).andExpect(status().isOk());

        String offered = createRequest(user, water(5));
        fx.match(offered, volunteer, 5, Map.of(tank, 5.0));
        postAs(user, "/requests/" + offered + "/cancel", null).andExpect(status().isOk());

        String rejected = createRequest(user, water(5));
        fx.match(rejected, volunteer, 5, Map.of(tank, 5.0));
        postAs(volunteer, "/requests/" + rejected + "/respond", "{\"action\":\"REJECT\"}").andExpect(status().isOk());

        getAs(volunteer, "/tasks/history").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].request_id").value(accepted))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));
        assertThat((List<Object>) stored(volunteer.id()).get("past_request_ids")).containsExactly(accepted);
        getAs(org, "/handovers/history").andExpect(jsonPath("$.handovers.length()").value(0)); // nothing was handed over
    }

    @Test
    void historiesAreForTheirRolesOnly() throws Exception {
        getAs(fx.user(), "/tasks/history").andExpect(status().isForbidden());
        getAs(fx.user(), "/handovers/history").andExpect(status().isForbidden());
        getAs(fx.volunteer(10), "/handovers/history").andExpect(status().isForbidden());
        getAs(fx.organisation(), "/tasks/history").andExpect(status().isForbidden());
    }
}
