package com.spe.resource.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.spe.resource.repository.FakeCoordinator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for tests that drive the whole app over HTTP, with storage played by one shared fake
 * Coordinator (emptied before each test). Subclasses share one Spring context.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(EndToEndTest.TestMail.class)
abstract class EndToEndTest {

    static final FakeCoordinator coord = start();
    static final RecordingMailer mailer = new RecordingMailer();

    @TestConfiguration
    static class TestMail {
        @Bean
        @Primary
        RecordingMailer testMailer() {
            return mailer;
        }
    }

    private static FakeCoordinator start() {
        try {
            return new FakeCoordinator(); // stopped when the JVM exits
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry r) {
        r.add("app.coordinator.url", coord::url);
        r.add("app.storage.retry-backoff", () -> "1ms");
    }

    static final double LAT = 12.9716, LNG = 77.5946;

    @Autowired MockMvc mvc;
    final JsonMapper json = JsonMapper.builder().build();

    /** An account created through POST /auth/register. */
    record Account(String id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }

    @BeforeEach
    void clearStorage() {
        coord.docs.clear();
        coord.requests.clear();
        coord.forced.clear();
        coord.landThen503 = false;
        coord.partialQueries = false;
        coord.beforePut = () -> { };
        mailer.reset();
    }

    static String registerBody(String type, String email, String extra) {
        return """
                {"userType":"%s","name":"Asha","email":"%s","contact":"+91 98450 00000",
                 "password":"correct horse","lat":%s,"lng":%s%s}""".formatted(type, email, LAT, LNG, extra);
    }

    ResultActions register(String body) throws Exception {
        return mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    Account newAccount(String type, String email, String extra) throws Exception {
        JsonNode n = body(register(registerBody(type, email, extra)));
        return new Account(n.get("id").asString(), n.get("token").asString());
    }

    JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** Someone else (e.g. the Matching Service) changes stored fields: a new version, same indexes. */
    void patchStored(String key, Map<String, Object> fields) {
        FakeCoordinator.Doc d = coord.docs.get(key);
        Map<String, Object> value = new LinkedHashMap<>(d.value());
        value.putAll(fields);
        coord.docs.put(key, new FakeCoordinator.Doc(d.version() + 1, value, d.indexes()));
    }

    long writes() {
        return coord.requests.stream().filter(r -> r.method().equals("PUT")).count();
    }
}
