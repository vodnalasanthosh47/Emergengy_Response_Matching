package com.spe.resource.controllers;

import tools.jackson.databind.JsonNode;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.resource.services.domain.Geohash;
import com.spe.resource.services.domain.Keys;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.ResultActions;

/** Register and login through the whole app, with storage played by a fake Coordinator. */
class AuthFlowTest extends EndToEndTest {

    @Autowired JwtDecoder jwtDecoder;

    static String body(String type, String email, String extra) {
        return registerBody(type, email, extra);
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    String idOf(ResultActions r) throws Exception {
        return body(r).get("id").asString();
    }

    @Test
    void registerUser() throws Exception {
        ResultActions r = register(body("user", "Asha@Example.com", "")).andExpect(status().isCreated());
        String id = idOf(r);
        assertThat(id).matches("user:[0-9a-f]{8}:.*");

        Map<String, Object> stored = coord.docs.get(id).value();
        assertThat(stored).containsEntry("user_id", id).containsEntry("email", "asha@example.com")
                .containsEntry("tokenVersion", 1).containsEntry("name", "Asha")
                .containsEntry("location", Map.of("lat", LAT, "lng", LNG, "geoCell", Geohash.encode(LAT, LNG)))
                .doesNotContainKeys("extra", "password");
        assertThat((String) stored.get("passwordHash")).startsWith("$2").isNotEqualTo("correct horse");
        assertThat(coord.docs.get(id).indexes()).containsEntry("collection", "user");

        // the email is claimed for this account
        assertThat(coord.docs.get(Keys.emailClaim("asha@example.com")).value()).containsEntry("accountId", id);

        // the token identifies the new account
        String token = json.readTree(r.andReturn().getResponse().getContentAsString()).get("token").asString();
        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo(id);
        assertThat(jwt.getClaimAsString("role")).isEqualTo("user");
    }

    @Test
    void registerVolunteerStartsAvailableWithFullCapacity() throws Exception {
        String id = idOf(register(body("volunteer", "v@example.com", ",\"totalCapacity\":40,\"transportSeats\":3"))
                .andExpect(status().isCreated()));
        assertThat(coord.docs.get(id).value()).containsEntry("volunteer_id", id)
                .containsEntry("totalCapacity", 40.0).containsEntry("currentCapacity", 40.0)
                .containsEntry("transportSeats", 3).containsEntry("available_status", "AVAILABLE")
                .containsEntry("active_request_ids", List.of()).containsEntry("successfulRuns", 0);
        assertThat(coord.docs.get(id).indexes()).containsEntry("status", "AVAILABLE").containsEntry("currentCapacity", 40.0);
    }

    @Test
    void volunteerNeedsCapacity() throws Exception {
        register(body("volunteer", "v@example.com", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("TotalCapacity must be positive for volunteers."));
        register(body("volunteer", "v@example.com", ",\"totalCapacity\":10,\"transportSeats\":-1"))
                .andExpect(status().isBadRequest());
        assertThat(coord.docs).isEmpty(); // bad input never claims the email
    }

    /** Organisations are stored by region: their key carries their home cell. */
    @Test
    void registerOrganisation() throws Exception {
        String id = idOf(register(body("organisation", "relief@example.org", "")).andExpect(status().isCreated()));
        assertThat(id).startsWith("organisation:" + Geohash.encode(LAT, LNG) + ":");
        assertThat(coord.docs.get(id).value()).containsEntry("org_id", id);
    }

    @Test
    void emailIsUniqueIgnoringCase() throws Exception {
        register(body("user", "asha@example.com", "")).andExpect(status().isCreated());
        register(body("volunteer", "ASHA@example.com ", ",\"totalCapacity\":5"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Email already registered."));
    }

    /** Two registrations with one email at the same moment: exactly one wins. */
    @Test
    void concurrentRegistrationsWithOneEmail() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Callable<Integer> c = () -> register(body("user", "race@example.com", ""))
                    .andReturn().getResponse().getStatus();
            results.add(pool.submit(c));
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) {
            statuses.add(f.get());
        }
        pool.shutdown();
        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
    }

    /** A registration that crashed after claiming the email: the claim is taken over after 5 min. */
    @Test
    void staleClaimIsTakenOver() throws Exception {
        String key = Keys.emailClaim("asha@example.com");
        coord.bump(key, Map.of("email_key", key, "accountId", "user:dead0000:never-created",
                "claimedAt", Instant.now().minus(Duration.ofMinutes(10)).toString()));

        String id = idOf(register(body("user", "asha@example.com", "")).andExpect(status().isCreated()));
        assertThat(coord.docs.get(key).value()).containsEntry("accountId", id);
    }

    /** ...but a fresh one may still be finishing, so it is left alone. */
    @Test
    void freshClaimOfMissingAccountIsInProgress() throws Exception {
        String key = Keys.emailClaim("asha@example.com");
        coord.bump(key, Map.of("email_key", key, "accountId", "user:dead0000:not-yet",
                "claimedAt", Instant.now().minusSeconds(30).toString()));
        register(body("user", "asha@example.com", ""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Registration in progress."));
    }

    @Test
    void invalidInputIs400() throws Exception {
        register(body("admin", "a@example.com", "")).andExpect(status().isBadRequest());
        register(body("user", "not-an-email", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Email must be a well-formed email address."));
        register(body("user", "a@example.com", "").replace("correct horse", "short"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Password must be 8 to 72 characters."));
        register(body("user", "a@example.com", "").replace("\"lat\":12.9716", "\"lat\":95"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void storageDownIs503() throws Exception {
        for (int i = 0; i < 5; i++) {
            coord.forced.add(503);
        }
        register(body("user", "a@example.com", "")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void loginWorksWithAnyEmailCase() throws Exception {
        String id = idOf(register(body("volunteer", "v@example.com", ",\"totalCapacity\":5")));
        ResultActions r = login(" V@Example.com ", "correct horse").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        String token = json.readTree(r.andReturn().getResponse().getContentAsString()).get("token").asString();
        assertThat(jwtDecoder.decode(token).getClaimAsString("role")).isEqualTo("volunteer");
    }

    /** Wrong password and unknown email look the same, so emails cannot be probed. */
    @Test
    void badLoginsAreIndistinguishable() throws Exception {
        register(body("user", "asha@example.com", ""));
        login("asha@example.com", "wrong password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password."));
        login("nobody@example.com", "correct horse").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password."));
    }

    /** Every account gives an address at sign-up (it can be changed later with PUT /me). */
    @Test
    void everyAccountNeedsAnAddress() throws Exception {
        String noPlace = """
                {"userType":"%s","name":"Asha","email":"%s","contact":"+91 98450 00000","password":"correct horse"%s}""";
        for (String[] c : new String[][] {{"user", ""}, {"organisation", ""}, {"volunteer", ",\"totalCapacity\":40"}}) {
            register(noPlace.formatted(c[0], c[0] + "@example.com", c[1])).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("An address (lat and lng) is required."));
        }
    }
}
