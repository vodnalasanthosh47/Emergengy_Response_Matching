package com.spe.request.flows;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Role rules per endpoint, and the token checks shared with the Resource Service. */
class SecurityRulesTest extends EndToEndTest {

    @Test
    void rolesPerEndpoint() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(10), org = fx.organisation();
        String id = createRequest(user, water(5));

        getAs(user, "/tasks").andExpect(status().isForbidden());
        getAs(volunteer, "/requests").andExpect(status().isForbidden());
        postAs(org, "/requests/" + id + "/cancel", null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Not allowed for your role."));
        postAs(user, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}").andExpect(status().isForbidden());
        postAs(volunteer, "/requests/" + id + "/pickup", "{\"resource_id\":\"r\",\"pickup_otp\":\"1\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void tokens() throws Exception {
        mvc.perform(get("/requests")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Authentication required."));
        mvc.perform(get("/requests").header("Authorization", "Bearer nope")).andExpect(status().isUnauthorized());

        Account user = fx.user();
        fx.patch(user.id(), Map.of("tokenVersion", 2)); // password changed: tv 1 tokens are revoked
        getAs(user, "/requests").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("Token revoked."));

        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
