package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Q2/Q3/Q12: accept, reject and abandon. Unassigning gives everything back and re-matches. */
class VolunteerOfferTest extends EndToEndTest {

    Account user, volunteer, org;
    String resource, id;

    @BeforeEach
    void matched() throws Exception {
        user = fx.user();
        volunteer = fx.volunteer(40);
        org = fx.organisation();
        resource = fx.resource(org, "WATER", 100);
        id = createRequest(user, water(20));
        fx.match(id, volunteer, 20, Map.of(resource, 20.0));
        BROKER.reset();
    }

    ResultActions respond(Account who, String action) throws Exception {
        return postAs(who, "/requests/" + id + "/respond", "{\"action\":\"" + action + "\"}");
    }

    @Test
    void acceptIsIdempotent() throws Exception {
        respond(volunteer, "ACCEPT").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        respond(volunteer, "ACCEPT").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertThat(stored(id)).containsEntry("acceptedAt", "2026-11-19T10:00:00Z");
        assertThat(BROKER.notified("ACCEPTED")).containsExactly("notify.user." + user.id()); // once
    }

    @Test
    void onlyTheAssignedVolunteerResponds() throws Exception {
        respond(fx.volunteer(40), "ACCEPT").andExpect(status().isForbidden());
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"MAYBE\"}").andExpect(status().isBadRequest());
    }

    /** Rejecting gives the stock and the capacity back and sends the request to matching again. */
    @Test
    void rejectReleasesAndRequeues() throws Exception {
        respond(volunteer, "REJECT").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(stored(resource)).containsEntry("quantityAvailable", 100.0).containsEntry("reservations", Map.of());
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0)
                .containsEntry("active_request_ids", List.of()).containsEntry("available_status", "AVAILABLE");
        assertThat(stored(id)).containsEntry("allocations", List.of()).containsEntry("volunteerLoad", 0.0)
                .containsEntry("rejected_volunteer_ids", List.of(volunteer.id()));
        assertThat(stored(id).get("assigned_volunteer_id")).isNull();
        assertThat(stored(id).get("pickup_otp")).isNull();

        assertThat(BROKER.created()).containsExactly(id);
        assertThat(BROKER.notified("TASK_WITHDRAWN")).containsExactlyInAnyOrder(
                "notify.volunteer." + volunteer.id(), "notify.organisation." + org.id(), "notify.user." + user.id());
    }

    @Test
    void abandonOnlyAfterAcceptingAndBeforePickup() throws Exception {
        respond(volunteer, "ABANDON").andExpect(status().isConflict()); // not accepted yet
        respond(volunteer, "ACCEPT");
        respond(volunteer, "ABANDON").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void noAbandonAfterPickup() throws Exception {
        respond(volunteer, "ACCEPT");
        fx.patch(id, Map.of("allocations", List.of(Map.of("resource_id", resource, "quantity", 20.0,
                "pickedUpAt", "2026-11-19T10:05:00Z"))));
        respond(volunteer, "ABANDON").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Goods already picked up."));
        assertThat(stored(id)).containsEntry("status", "ACCEPTED");
    }
}
