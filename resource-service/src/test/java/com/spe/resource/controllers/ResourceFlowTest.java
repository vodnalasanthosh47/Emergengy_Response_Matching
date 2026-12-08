package com.spe.resource.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** POST/PUT/GET /resources through the whole app. */
class ResourceFlowTest extends EndToEndTest {

    static final String WAREHOUSE = """
            {"type":"water","is_mobile":false,"lat":12.9716,"lng":77.5946,"totalQuantity":2000,"measuringMetric":"mL"}""";
    static final String TRUCK = """
            {"type":"FOOD","is_mobile":true,"lat":12.9716,"lng":77.5946,"totalQuantity":500,"measuringMetric":"kg"}""";

    ResultActions create(Account org, String body) throws Exception {
        return mvc.perform(post("/resources").header("Authorization", org.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions update(Account org, String id, String body) throws Exception {
        return mvc.perform(put("/resources/" + id).header("Authorization", org.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions view(Account org, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", org.bearer()));
    }

    Account org(String email) throws Exception {
        return newAccount("organisation", email, "");
    }

    String newResource(Account org, String body) throws Exception {
        return body(create(org, body).andExpect(status().isCreated())).get("resource_id").asString();
    }

    @Test
    void registerNormalisesAndIsStoredByRegion() throws Exception {
        Account org = org("relief@example.org");
        String id = newResource(org, WAREHOUSE);

        String cell = Geohash.encode(12.9716, 77.5946);
        assertThat(id).startsWith("resource:" + cell + ":");
        assertThat(coord.docs.get(id).value()).containsEntry("provider_org_id", org.id())
                .containsEntry("type", "WATER").containsEntry("is_mobile", false)
                .containsEntry("totalQuantity", 2.0).containsEntry("quantityAvailable", 2.0)
                .containsEntry("measuringMetric", "L").containsEntry("status", "AVAILABLE")
                .containsEntry("reservations", Map.of());
        assertThat(coord.docs.get(id).indexes()).containsEntry("homeCell", cell).containsEntry("type", "WATER")
                .containsEntry("status", "AVAILABLE").containsEntry("quantityAvailable", 2.0)
                .containsEntry("provider_org_id", org.id());
    }

    @Test
    void registerRejectsBadInput() throws Exception {
        Account org = org("relief@example.org");
        create(org, TRUCK.replace("FOOD", "TRANSPORT")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Type must be WATER, FOOD, MEDICINE or SHELTER."));
        create(org, TRUCK.replace("FOOD", "GOLD")).andExpect(status().isBadRequest());
        create(org, TRUCK.replace("\"kg\"", "\"L\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unsupported unit for FOOD: L."));
        create(org, """
                {"type":"SHELTER","is_mobile":false,"lat":1,"lng":1,"totalQuantity":2.5,"measuringMetric":"beds"}"""
        ).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Beds must be a whole number."));
        create(org, TRUCK.replace("\"is_mobile\":true,", "")).andExpect(status().isBadRequest());
        assertThat(coord.docs.keySet()).noneMatch(k -> k.startsWith("resource:"));
    }

    static final String MEDICINE = """
            {"type":"MEDICINE","is_mobile":false,"lat":12.9716,"lng":77.5946,"totalQuantity":200,"measuringMetric":"units","item":"paracetamol-500-mg-tablet"}""";

    @Test
    void medicineStockNamesACatalogueEntry() throws Exception {
        Account org = org("relief@example.org");
        String id = newResource(org, MEDICINE);
        assertThat(coord.docs.get(id).value()).containsEntry("item", "paracetamol-500-mg-tablet")
                .containsEntry("itemName", "Paracetamol 500 mg tablet");
        assertThat(coord.docs.get(id).indexes()).containsEntry("item", "paracetamol-500-mg-tablet");

        create(org, MEDICINE.replace(",\"item\":\"paracetamol-500-mg-tablet\"", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Choose which medicine."));
        create(org, MEDICINE.replace("paracetamol-500-mg-tablet", "snake-oil")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("That medicine isn't in the list."));
        create(org, WAREHOUSE.replace("}", ",\"item\":\"paracetamol-500-mg-tablet\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Only medicines name an item."));
    }

    /** Unused stock can be removed; stock promised to a request, or a shelter with guests, cannot. */
    @Test
    void onlyResourcesNothingDependsOnCanBeRemoved() throws Exception {
        Account org = org("relief@example.org");
        String unused = newResource(org, WAREHOUSE);
        String promised = newResource(org, TRUCK);
        String hosting = newResource(org, MEDICINE);
        patchStored(promised, Map.of("reservations", Map.of("request:ab12cd34:q1", 10.0)));
        patchStored(hosting, Map.of("occupants", Map.of("request:ab12cd34:q2", 2.0)));

        mvc.perform(delete("/resources/" + promised).header("Authorization", org.bearer())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Some of it is promised to active requests; deactivate it to stop new ones."));
        mvc.perform(delete("/resources/" + hosting).header("Authorization", org.bearer())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Guests are still checked in here; check them out first."));
        mvc.perform(delete("/resources/" + unused).header("Authorization", newAccount("organisation", "other@example.org", "").bearer()))
                .andExpect(status().isForbidden());

        mvc.perform(delete("/resources/" + unused).header("Authorization", org.bearer())).andExpect(status().isNoContent());
        mvc.perform(delete("/resources/" + unused).header("Authorization", org.bearer())).andExpect(status().isNoContent()); // again: no-op

        assertThat(coord.docs.get(unused).value()).containsEntry("status", "INACTIVE").containsKey("removedAt");
        view(org, "/resources").andExpect(jsonPath("$.resources[*].resource_id").value(not(hasItem(unused))));
        update(org, unused, "{\"active\":true}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("This resource was removed."));
    }

    @Test
    void theMedicineListIsPublic() throws Exception {
        mvc.perform(get("/catalogue/medicines")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("paracetamol-500-mg-tablet"))
                .andExpect(jsonPath("$[0].name").value("Paracetamol 500 mg tablet"))
                .andExpect(jsonPath("$[0].category").value("Pain and fever"));
    }

    @Test
    void onlyOrganisationsManageResources() throws Exception {
        Account user = newAccount("user", "asha@example.com", "");
        create(user, TRUCK).andExpect(status().isForbidden());
        view(user, "/resources").andExpect(status().isForbidden());
    }

    @Test
    void viewOwnResourceOnly() throws Exception {
        Account org = org("relief@example.org");
        Account other = org("other@example.org");
        String id = newResource(org, TRUCK);

        view(org, "/resources/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.resource_id").value(id))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.updatedAt").exists());
        view(other, "/resources/" + id).andExpect(status().isForbidden());
        view(org, "/resources/resource:tdr1w:missing").andExpect(status().isNotFound());
    }

    /** /resources/{id} must never become a way to read other records. */
    @Test
    void nonResourceKeysAreNotFound() throws Exception {
        Account org = org("relief@example.org");
        Account user = newAccount("user", "asha@example.com", "");
        view(org, "/resources/" + user.id()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No such resource."));
        view(org, "/resources/" + org.id()).andExpect(status().isNotFound());
        view(org, "/resources/garbage").andExpect(status().isNotFound());
        update(org, user.id(), "{\"active\":false}").andExpect(status().isNotFound());
        assertThat(coord.docs.get(user.id()).value()).containsKey("passwordHash"); // untouched
    }

    @Test
    void deactivateAndReactivate() throws Exception {
        Account org = org("relief@example.org");
        String id = newResource(org, TRUCK);

        update(org, id, "{\"active\":false}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        assertThat(coord.docs.get(id).indexes()).containsEntry("status", "INACTIVE");

        long before = writes();
        update(org, id, "{\"active\":false}").andExpect(status().isOk()); // already inactive
        assertThat(writes()).isEqualTo(before);

        update(org, id, "{\"active\":true}").andExpect(jsonPath("$.status").value("AVAILABLE"));

        // all stock reserved meanwhile: reactivating gives DEPLETED
        update(org, id, "{\"active\":false}");
        patchStored(id, Map.of("quantityAvailable", 0.0, "reservations", Map.of("request:a:1", 500.0)));
        update(org, id, "{\"active\":true}").andExpect(jsonPath("$.status").value("DEPLETED"));
        // reservations made by other services survive our update
        assertThat(coord.docs.get(id).value()).containsEntry("reservations", Map.of("request:a:1", 500.0));
    }

    @Test
    void onlyMobileResourcesMove() throws Exception {
        Account org = org("relief@example.org");
        String truck = newResource(org, TRUCK);
        String warehouse = newResource(org, WAREHOUSE);

        update(org, truck, "{\"lat\":13.0827,\"lng\":80.2707}").andExpect(status().isOk());
        assertThat(coord.docs.get(truck).indexes()).containsEntry("geoCell", Geohash.encode(13.0827, 80.2707))
                .containsEntry("homeCell", Geohash.encode(12.9716, 77.5946)); // key, and so shard, unchanged

        update(org, warehouse, "{\"lat\":13.0827,\"lng\":80.2707}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("A stationary resource cannot move."));
        update(org, truck, "{\"lat\":13.0}").andExpect(status().isBadRequest());
    }

    @Test
    void othersCannotUpdate() throws Exception {
        Account org = org("relief@example.org");
        Account other = org("other@example.org");
        String id = newResource(org, TRUCK);
        long before = writes();
        update(other, id, "{\"active\":false}").andExpect(status().isForbidden());
        assertThat(writes()).isEqualTo(before);
    }

    @Test
    void listShowsOnlyOwnResourcesWithFilters() throws Exception {
        Account org = org("relief@example.org");
        Account other = org("other@example.org");
        String truck = newResource(org, TRUCK);
        String warehouse = newResource(org, WAREHOUSE);
        newResource(other, TRUCK);
        update(org, truck, "{\"active\":false}");

        view(org, "/resources").andExpect(status().isOk())
                .andExpect(jsonPath("$.resources.length()").value(2))
                .andExpect(jsonPath("$.partial").value(false));
        view(org, "/resources?status=inactive").andExpect(jsonPath("$.resources.length()").value(1))
                .andExpect(jsonPath("$.resources[0].resource_id").value(truck));
        view(org, "/resources?type=WATER").andExpect(jsonPath("$.resources[0].resource_id").value(warehouse));
        view(other, "/resources").andExpect(jsonPath("$.resources.length()").value(1));

        view(org, "/resources?status=LOST").andExpect(status().isBadRequest());
        view(org, "/resources?type=TRANSPORT").andExpect(status().isBadRequest());

        // the query carries the owner filter and the configured limit
        Map<String, Object> q = coord.requests.stream().filter(r -> r.path().equals("/internal/query"))
                .findFirst().orElseThrow().body();
        assertThat(q).containsEntry("limit", 200);
        assertThat((Map<String, Object>) q.get("filter")).containsEntry("indexes.provider_org_id", org.id())
                .containsEntry("indexes.collection", "resource");
    }

    /** A shard is down: the list still comes back, flagged partial. */
    @Test
    void listIsPartialWhenAShardIsDown() throws Exception {
        Account org = org("relief@example.org");
        newResource(org, TRUCK);
        coord.partialQueries = true;
        view(org, "/resources").andExpect(status().isOk()).andExpect(jsonPath("$.partial").value(true));
    }
}
