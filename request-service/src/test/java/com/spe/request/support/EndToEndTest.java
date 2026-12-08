package com.spe.request.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.spe.request.repository.FakeCoordinator;
import java.time.Clock;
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
 * Base for tests that drive the whole app over HTTP. Storage is a fake Coordinator, RabbitMQ a
 * recording publisher, and time a clock the test moves. All are shared and reset before each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(EndToEndTest.TestBeans.class)
public abstract class EndToEndTest {

    protected static final MovableClock CLOCK = new MovableClock();
    protected static final RecordingPublisher BROKER = new RecordingPublisher();
    protected static final FakeCoordinator COORD = start();

    private static FakeCoordinator start() {
        try {
            FakeCoordinator c = new FakeCoordinator(); // stopped when the JVM exits
            c.clock = CLOCK::instant;
            return c;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        @Primary
        RecordingPublisher testPublisher() {
            return BROKER;
        }
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("app.coordinator.url", COORD::url);
        r.add("app.storage.retry-backoff", () -> "1ms");
        r.add("app.maintenance.enabled", () -> "false"); // tests run the loop by hand
        r.add("app.rides.enabled", () -> "false");
    }

    @Autowired protected MockMvc mvc;
    protected final JsonMapper json = JsonMapper.builder().build();
    protected final Fixtures fx = new Fixtures(COORD, CLOCK);

    @BeforeEach
    void resetWorld() {
        COORD.docs.clear();
        COORD.requests.clear();
        COORD.forced.clear();
        COORD.landThen503 = false;
        COORD.partialQueries = false;
        COORD.beforePut = () -> { };
        BROKER.reset();
        CLOCK.reset();
    }

    protected ResultActions postAs(Fixtures.Account who, String path, String body) throws Exception {
        return mvc.perform(post(path).header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body == null ? "{}" : body));
    }

    protected ResultActions getAs(Fixtures.Account who, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", who.bearer()));
    }

    protected JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** POST /requests for {@code user}; returns the new request's ID. */
    protected String createRequest(Fixtures.Account user, String body) throws Exception {
        return body(postAs(user, "/requests", body)).get("request_id").asString();
    }

    protected static String water(double litres) {
        return """
                {"type":"WATER","quantityRequired":%s,"measuringMetric":"L","lat":12.9716,"lng":77.5946}""".formatted(litres);
    }

    protected java.util.Map<String, Object> stored(String key) {
        return fx.value(key);
    }
}
