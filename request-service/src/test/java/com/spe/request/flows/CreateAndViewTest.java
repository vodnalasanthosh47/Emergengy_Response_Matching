package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Q1 create, Q10 views, and the user's own list. */
class CreateAndViewTest extends EndToEndTest {

    @Test
    void createSavesPendingAndHandsToMatching() throws Exception {
        Account user = fx.user();
        JsonNode res = body(postAs(user, "/requests", water(20)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.delivery_otp").value(matchesPattern("\\d{6}"))));
        String id = res.get("request_id").asString();

        assertThat(id).matches("request:[0-9a-f]{8}:.*");
        assertThat(stored(id)).containsEntry("user_id", user.id()).containsEntry("type", "WATER")
                .containsEntry("mode", "DELIVERY").containsEntry("quantityRequired", 20.0)
                .containsEntry("measuringMetric", "L").containsEntry("status", "PENDING")
                .containsEntry("allocations", List.of()).containsEntry("matchAttempts", 0)
                .containsEntry("releasePending", false).containsEntry("timeOfRequest", "2026-11-19T10:00:00Z")
                .containsEntry("delivery_otp", res.get("delivery_otp").asString());
        assertThat(COORD.docs.get(id).indexes()).containsEntry("status", "PENDING").containsEntry("user_id", user.id());
        assertThat(BROKER.created()).containsExactly(id);
        assertThat(BROKER.sent.getFirst().body()).containsEntry("type", "WATER").containsKey("geoCell");
    }

    /** The broker is down: the request is still saved (202) and published later by maintenance. */
    @Test
    void brokerDownStillSaves() throws Exception {
        BROKER.down = true;
        String id = body(postAs(fx.user(), "/requests", water(5)).andExpect(status().isAccepted())).get("request_id").asString();
        assertThat(stored(id)).containsEntry("status", "PENDING");
        assertThat(BROKER.created()).isEmpty();
    }

    @Test
    void createValidates() throws Exception {
        Account user = fx.user();
        String transport = """
                {"type":"TRANSPORT","quantityRequired":2,"measuringMetric":"seats","lat":12.97,"lng":77.59}""";
        postAs(user, "/requests", transport).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Destination is required for TRANSPORT."));
        String id = createRequest(user, transport.replace("}", ",\"destination\":{\"lat\":13.0,\"lng\":80.2}}"));
        assertThat(stored(id)).containsEntry("mode", "SERVICE").containsEntry("destination", Map.of("lat", 13.0, "lng", 80.2));

        postAs(user, "/requests", water(5).replace("WATER", "GOLD")).andExpect(status().isBadRequest());
        postAs(user, "/requests", water(5).replace("\"L\"", "\"kg\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unsupported unit for WATER: kg."));
        postAs(fx.volunteer(10), "/requests", water(5)).andExpect(status().isForbidden());
    }

    /** The names people picked are kept, so screens can show them without a geocoder; blank means none. */
    @Test
    void placeNamesAreKeptWithThePoints() throws Exception {
        String id = createRequest(fx.user(), """
                {"type":"TRANSPORT","quantityRequired":1,"measuringMetric":"seats","lat":12.97,"lng":77.59,
                 "place":"  Malleshwaram, Bengaluru ","destination":{"lat":13.0,"lng":80.2,"place":"Chennai Central"}}""");
        assertThat(stored(id).get("location")).isEqualTo(Map.of("lat", 12.97, "lng", 77.59,
                "geoCell", com.spe.request.services.domain.Geohash.encode(12.97, 77.59), "place", "Malleshwaram, Bengaluru"));
        assertThat(stored(id)).containsEntry("destination", Map.of("lat", 13.0, "lng", 80.2, "place", "Chennai Central"));

        String blank = createRequest(fx.user(), water(5).replace("}", ",\"place\":\"   \"}"));
        assertThat(((Map<?, ?>) stored(blank).get("location")).containsKey("place")).isFalse();
    }

    @Test
    void medicineRequestsNameACatalogueEntry() throws Exception {
        Account user = fx.user();
        String medicine = """
                {"type":"MEDICINE","quantityRequired":10,"measuringMetric":"units","lat":12.97,"lng":77.59,"item":"ors-sachet-who-low-osmolarity"}""";
        String id = createRequest(user, medicine);
        assertThat(stored(id)).containsEntry("item", "ors-sachet-who-low-osmolarity")
                .containsEntry("itemName", "ORS sachet (WHO low-osmolarity)");
        assertThat(COORD.docs.get(id).indexes()).containsEntry("item", "ors-sachet-who-low-osmolarity");

        postAs(user, "/requests", medicine.replace(",\"item\":\"ors-sachet-who-low-osmolarity\"", ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Choose which medicine."));
        postAs(user, "/requests", medicine.replace("ors-sachet-who-low-osmolarity", "unicorn-tears"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("That medicine isn't in the list."));
        postAs(user, "/requests", water(5).replace("}", ",\"item\":\"ors-sachet-who-low-osmolarity\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Only medicines name an item."));
    }

        /** Each party sees only the OTP it must present; outsiders see nothing. */
    @Test
    void viewsAreFilteredByRole() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String res = fx.resource(org, "WATER", 100);
        String id = createRequest(user, water(20));
        fx.match(id, volunteer, 20, Map.of(res, 20.0));

        getAs(user, "/requests/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery_otp").exists()).andExpect(jsonPath("$.pickup_otp").doesNotExist())
                .andExpect(jsonPath("$.otpFailures").doesNotExist()).andExpect(jsonPath("$.updatedAt").exists());
        getAs(volunteer, "/requests/" + id).andExpect(jsonPath("$.pickup_otp").value("246810"))
                .andExpect(jsonPath("$.delivery_otp").doesNotExist());
        getAs(org, "/requests/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickup_otp").doesNotExist()).andExpect(jsonPath("$.delivery_otp").doesNotExist())
                .andExpect(jsonPath("$.volunteer").doesNotExist()); // not accepted yet

        getAs(fx.user(), "/requests/" + id).andExpect(status().isForbidden());
        getAs(fx.organisation(), "/requests/" + id).andExpect(status().isForbidden());
        getAs(user, "/requests/" + user.id()).andExpect(status().isNotFound()); // not a request key
    }

    @Test
    void volunteerTasks() throws Exception {
        Account volunteer = fx.volunteer(40);
        String id = createRequest(fx.user(), water(10));
        fx.match(id, volunteer, 10, Map.of(fx.resource(fx.organisation(), "WATER", 50), 10.0));
        getAs(volunteer, "/tasks").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].request_id").value(id))
                .andExpect(jsonPath("$[0].pickup_otp").value("246810"));
    }

    @Test
    void usersListOnlyTheirOwnRequests() throws Exception {
        Account me = fx.user(), other = fx.user();
        createRequest(me, water(1));
        createRequest(me, water(2));
        createRequest(other, water(3));
        getAs(me, "/requests").andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.length()").value(2))
                .andExpect(jsonPath("$.requests[0].delivery_otp").exists())
                .andExpect(jsonPath("$.partial").value(false));
    }

    /**
     * The apps never read other records: the view names the volunteer (to the requester only once
     * they have accepted), and tells the volunteer where to collect.
     */
    @Test
    void viewsCarryTheVolunteerAndThePickups() throws Exception {
        Account user = fx.user(), volunteer = fx.volunteer(40), org = fx.organisation();
        String tank = fx.resource(org, "WATER", 50);
        String id = createRequest(user, water(10));
        getAs(user, "/requests/" + id).andExpect(jsonPath("$.volunteer").doesNotExist());

        fx.match(id, volunteer, 10, Map.of(tank, 10.0));
        getAs(user, "/requests/" + id).andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.volunteer").doesNotExist()); // only offered, not accepted yet
        getAs(volunteer, "/requests/" + id).andExpect(jsonPath("$.volunteer.name").value("Ravi"));

        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}").andExpect(status().isOk());
        getAs(user, "/requests/" + id).andExpect(jsonPath("$.volunteer.name").value("Ravi"))
                .andExpect(jsonPath("$.pickups").doesNotExist());
        getAs(volunteer, "/tasks").andExpect(jsonPath("$[0].pickups[0].resource_id").value(tank))
                .andExpect(jsonPath("$[0].pickups[0].quantity").value(10.0))
                .andExpect(jsonPath("$[0].pickups[0].location.geoCell").value("tdr1w"))
                .andExpect(jsonPath("$[0].pickups[0].organisation").exists());
    }
}
