package com.spe.resource.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.resource.services.domain.Geohash;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** GET/PUT /me and PUT /me/duty through the whole app. */
class ProfileFlowTest extends EndToEndTest {

    ResultActions getMe(Account a) throws Exception {
        return mvc.perform(get("/me").header("Authorization", a.bearer()));
    }

    ResultActions putMe(Account a, String body) throws Exception {
        return mvc.perform(put("/me").header("Authorization", a.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions duty(Account a, boolean onDuty) throws Exception {
        return mvc.perform(put("/me/duty").header("Authorization", a.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"onDuty\":" + onDuty + "}"));
    }

    Account volunteer() throws Exception {
        return newAccount("volunteer", "v@example.com", ",\"totalCapacity\":40,\"transportSeats\":2");
    }

    Map<String, Object> stored(Account a) {
        return coord.docs.get(a.id()).value();
    }

    @Test
    void viewHidesSecrets() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        getMe(a).andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(a.id()))
                .andExpect(jsonPath("$.name").value("Asha"))
                .andExpect(jsonPath("$.updatedAt").value("2026-11-18T12:00:00Z"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.tokenVersion").doesNotExist());
    }

    @Test
    void updateBasics() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        putMe(a, "{\"name\":\" Asha K \",\"contact\":\"112\",\"pushToken\":\"device-1\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha K"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertThat(stored(a)).containsEntry("name", "Asha K").containsEntry("contact", "112")
                .containsEntry("pushToken", "device-1");
        assertThat(coord.docs.get(a.id()).version()).isEqualTo(2);
    }

    /** Sending what is already stored writes nothing. */
    @Test
    void unchangedUpdateWritesNothing() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        long before = writes();
        putMe(a, "{\"name\":\"Asha\"}").andExpect(status().isOk());
        putMe(a, "{}").andExpect(status().isOk());
        assertThat(writes()).isEqualTo(before);
    }

    /** A new location gets a new geoCell; the key, and so the shard, stay the same. */
    @Test
    void moveKeepsTheKey() throws Exception {
        Account a = newAccount("organisation", "relief@example.org", "");
        putMe(a, "{\"lat\":13.0827,\"lng\":80.2707}").andExpect(status().isOk());
        String cell = Geohash.encode(13.0827, 80.2707);
        assertThat(stored(a)).containsEntry("location", Map.of("lat", 13.0827, "lng", 80.2707, "geoCell", cell));
        assertThat(coord.docs.get(a.id()).indexes()).containsEntry("geoCell", cell)
                .containsEntry("homeCell", Geohash.encode(LAT, LNG)); // home cell (in the key) unchanged
        putMe(a, "{\"lat\":13.0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Lat and lng must be given together."));
    }

    /** 30 kg is promised to active requests: the total cannot drop below that. */
    @Test
    void capacityInUseIsProtected() throws Exception {
        Account v = volunteer();
        patchStored(v.id(), Map.of("currentCapacity", 10.0)); // 30 of 40 in use

        putMe(v, "{\"totalCapacity\":20}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Capacity in use: 30.0 kg is promised to active requests."));

        putMe(v, "{\"totalCapacity\":50,\"transportSeats\":4}").andExpect(status().isOk());
        assertThat(stored(v)).containsEntry("totalCapacity", 50.0).containsEntry("currentCapacity", 20.0)
                .containsEntry("transportSeats", 4).containsEntry("available_status", "AVAILABLE");

        putMe(v, "{\"totalCapacity\":30}").andExpect(status().isOk()); // exactly what is in use
        assertThat(stored(v)).containsEntry("currentCapacity", 0.0).containsEntry("available_status", "OCCUPIED");
        assertThat(coord.docs.get(v.id()).indexes()).containsEntry("status", "OCCUPIED");
    }

    /** Fields this service does not model (written by others) survive our updates. */
    @Test
    void otherServicesFieldsSurvive() throws Exception {
        Account v = volunteer();
        patchStored(v.id(), Map.of("active_request_ids", java.util.List.of("request:a:1"), "someFutureField", "keep me"));
        putMe(v, "{\"contact\":\"999\"}").andExpect(status().isOk());
        assertThat(stored(v)).containsEntry("active_request_ids", java.util.List.of("request:a:1"))
                .containsEntry("someFutureField", "keep me").containsEntry("contact", "999");
    }

    @Test
    void volunteerFieldsAreForVolunteers() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        putMe(a, "{\"totalCapacity\":10}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Only volunteers have transportSeats and totalCapacity."));
    }

    @Test
    void passwordChangeRevokesOldTokens() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");

        putMe(a, "{\"oldPassword\":\"wrong one\",\"newPassword\":\"battery staple\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("Old password is wrong."));
        putMe(a, "{\"newPassword\":\"battery staple\"}").andExpect(status().isBadRequest());

        JsonNode res = body(putMe(a, "{\"oldPassword\":\"correct horse\",\"newPassword\":\"battery staple\"}")
                .andExpect(status().isOk()));
        Account renewed = new Account(a.id(), res.get("token").asString());
        assertThat(stored(a)).containsEntry("tokenVersion", 2);

        getMe(a).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("Token revoked."));
        getMe(renewed).andExpect(status().isOk());
        login("asha@example.com", "battery staple").andExpect(status().isOk());
        login("asha@example.com", "correct horse").andExpect(status().isUnauthorized());
    }

    /**
     * The change landed but its reply was a 503. The retry sees the new password already set and
     * treats the change as done, instead of failing the old-password check.
     */
    @Test
    void passwordChangeSurvivesALostReply() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        coord.landThen503 = true;
        JsonNode res = body(putMe(a, "{\"oldPassword\":\"correct horse\",\"newPassword\":\"battery staple\"}")
                .andExpect(status().isOk()));
        assertThat(stored(a)).containsEntry("tokenVersion", 2); // bumped once, not twice
        getMe(new Account(a.id(), res.get("token").asString())).andExpect(status().isOk());
    }

    @Test
    void dutyToggle() throws Exception {
        Account v = volunteer();
        duty(v, false).andExpect(status().isOk()).andExpect(jsonPath("$.available_status").value("UNAVAILABLE"));
        assertThat(coord.docs.get(v.id()).indexes()).containsEntry("status", "UNAVAILABLE");

        long before = writes();
        duty(v, false).andExpect(status().isOk()); // already off duty: no write
        assertThat(writes()).isEqualTo(before);

        duty(v, true).andExpect(jsonPath("$.available_status").value("AVAILABLE"));
        patchStored(v.id(), Map.of("available_status", "UNAVAILABLE", "currentCapacity", 0.0));
        duty(v, true).andExpect(jsonPath("$.available_status").value("OCCUPIED")); // no capacity left
    }

    @Test
    void dutyIsForVolunteersOnly() throws Exception {
        Account a = newAccount("user", "asha@example.com", "");
        duty(a, false).andExpect(status().isForbidden());
        mvc.perform(put("/me/duty").header("Authorization", volunteer().bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }
}
