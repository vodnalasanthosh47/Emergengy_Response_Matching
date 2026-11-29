package com.spe.notification.support;

import com.spe.notification.repository.FakeCoordinator;
import com.spe.notification.repository.IndexBuilder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for tests over real HTTP and WebSocket connections to the running app. Storage is a fake
 * Coordinator; RabbitMQ is replaced by recorders (bindings, publishes, pushes), so messages are
 * handed in by calling the services, as the queue consumers would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true") // inline snapshot executor
@Import(LiveTest.Beans.class)
public abstract class LiveTest {

    protected static final MovableClock CLOCK = new MovableClock();
    protected static final FakeCoordinator COORD = start();
    protected static final RecordingBindings BINDINGS = new RecordingBindings();
    protected static final RecordingPublisher BROKER = new RecordingPublisher();
    protected static final RecordingPushSender PUSH = new RecordingPushSender();

    private static FakeCoordinator start() {
        try {
            FakeCoordinator c = new FakeCoordinator();
            c.clock = CLOCK::instant;
            return c;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration
    static class Beans {
        @Bean @Primary Clock testClock() { return CLOCK; }
        @Bean @Primary RecordingBindings testBindings() { return BINDINGS; }
        @Bean @Primary RecordingPublisher testPublisher() { return BROKER; }
        @Bean @Primary RecordingPushSender testPush() { return PUSH; }
        @Bean @Primary Executor snapshotExecutor() { return Runnable::run; } // snapshots happen inline
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("app.coordinator.url", COORD::url);
        r.add("app.storage.retry-backoff", () -> "1ms");
        r.add("app.pod-id", () -> "pod-1");
        r.add("app.streams.keep-alive", () -> "300ms");
        r.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false");
    }

    @LocalServerPort protected int port;
    protected final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();
    private final IndexBuilder indexes = new IndexBuilder();

    @BeforeEach
    void resetWorld() {
        COORD.docs.clear();
        COORD.requests.clear();
        COORD.forced.clear();
        BINDINGS.calls.clear();
        BROKER.sent.clear();
        BROKER.down = false;
        PUSH.pushes.clear();
        PUSH.failing = false;
        CLOCK.reset();
    }

    protected String url(String path) {
        return "http://localhost:" + port + path;
    }

    /** An account in storage at tokenVersion 1; returns its ID. */
    protected String account(String role, Map<String, Object> extra) {
        String uuid = UUID.randomUUID().toString();
        String id = role + ":" + uuid.substring(0, 8) + ":" + uuid;
        Map<String, Object> v = new LinkedHashMap<>(Map.of("name", "Ravi", "tokenVersion", 1, "email", uuid + "@example.com",
                "location", Map.of("lat", 12.97, "lng", 77.59, "geoCell", "tdr1w")));
        v.putAll(extra);
        put(id, v);
        return id;
    }

    protected String account(String role) {
        return account(role, Map.of());
    }

    /** A request of {@code userId}; returns its ID. */
    protected String request(String userId) {
        String uuid = UUID.randomUUID().toString();
        String id = "request:" + uuid.substring(0, 8) + ":" + uuid;
        put(id, new LinkedHashMap<>(Map.of("request_id", id, "user_id", userId, "status", "ACCEPTED", "type", "WATER",
                "location", Map.of("lat", 12.97, "lng", 77.59, "geoCell", "tdr1w"))));
        return id;
    }

    protected void put(String key, Map<String, Object> value) {
        long version = COORD.docs.containsKey(key) ? COORD.docs.get(key).version() : 0;
        COORD.docs.put(key, new FakeCoordinator.Doc(version + 1, value, indexes.build(key, value), Instant.now()));
    }

    protected Map<String, Object> stored(String key) {
        return COORD.docs.get(key).value();
    }

    protected HttpResponse<String> postTicket(String bearer, String scope) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url("/events/ticket")))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"scope\":\"" + scope + "\"}"));
        if (bearer != null) {
            req.header("Authorization", bearer);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** A ticket for {@code accountId} (as {@code role}) and {@code scope}. */
    protected String ticket(String accountId, String role, String scope) throws Exception {
        HttpResponse<String> res = postTicket(TestTokens.bearer(accountId, role), scope);
        if (res.statusCode() != 200) {
            throw new AssertionError("ticket refused: " + res.statusCode() + " " + res.body());
        }
        return json.readTree(res.body()).get("ticket").asString();
    }

    protected JsonNode parse(String body) {
        return json.readTree(body);
    }

}
