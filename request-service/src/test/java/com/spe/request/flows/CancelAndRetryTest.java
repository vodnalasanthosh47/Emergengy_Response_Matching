package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Q8 cancel and Q9 retry. */
class CancelAndRetryTest extends EndToEndTest {

    @Test
    void cancelPending() throws Exception {
        Account user = fx.user();
        String id = createRequest(user, water(5));
        postAs(user, "/requests/" + id + "/cancel", null).andExpect(jsonPath("$.status").value("CANCELLED"));
        postAs(user, "/requests/" + id + "/cancel", null).andExpect(status().isOk()); // idempotent
        assertThat(stored(id)).containsEntry("cancelledAt", "2026-11-19T10:00:00Z").containsEntry("releasePending", false);
        assertThat(BROKER.notified("REQUEST_CANCELLED")).containsExactly("notify.user." + user.id());
    }

    /** A matched request gives its stock and volunteer back, and everyone involved is told. */
    @Test
    void cancelMatchedReleasesEverything() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String res = fx.resource(org, "WATER", 100);
        String id = createRequest(user, water(20));
        fx.match(id, volunteer, 20, Map.of(res, 20.0));

        postAs(user, "/requests/" + id + "/cancel", null).andExpect(status().isOk());
        assertThat(stored(res)).containsEntry("quantityAvailable", 100.0).containsEntry("reservations", Map.of());
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0).containsEntry("active_request_ids", List.of())
                .containsEntry("successfulRuns", 0);
        assertThat(BROKER.notified("REQUEST_CANCELLED")).containsExactlyInAnyOrder(
                "notify.volunteer." + volunteer.id(), "notify.organisation." + org.id(), "notify.user." + user.id());
    }

    @Test
    void cancelRefusals() throws Exception {
        Account user = fx.user();
        String id = createRequest(user, water(5));
        postAs(fx.user(), "/requests/" + id + "/cancel", null).andExpect(status().isForbidden());

        fx.patch(id, Map.of("status", "MATCHING"));
        postAs(user, "/requests/" + id + "/cancel", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Busy, retry shortly."));

        fx.patch(id, Map.of("status", "ACCEPTED", "allocations", List.of(Map.of("resource_id", "resource:tdr1w:x",
                "quantity", 5.0, "pickedUpAt", "2026-11-19T10:00:00Z"))));
        postAs(user, "/requests/" + id + "/cancel", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Goods already picked up."));
    }

    /** An UNFULFILLED request starts a fresh search, open to everyone again. */
    @Test
    void retryUnfulfilled() throws Exception {
        Account user = fx.user();
        String id = createRequest(user, water(5));
        fx.patch(id, Map.of("status", "UNFULFILLED", "matchAttempts", 9, "rejected_volunteer_ids", List.of("volunteer:a:b")));
        BROKER.reset();

        postAs(user, "/requests/" + id + "/retry", null).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(stored(id)).containsEntry("matchAttempts", 0).containsEntry("rejected_volunteer_ids", List.of());
        postAs(user, "/requests/" + id + "/retry", null).andExpect(status().isOk()); // already pending
        assertThat(BROKER.created()).containsExactly(id); // published once

        fx.patch(id, Map.of("status", "COMPLETED"));
        postAs(user, "/requests/" + id + "/retry", null).andExpect(status().isConflict());
    }
}
