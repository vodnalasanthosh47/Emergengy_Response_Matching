package com.spe.matching.support;

import com.spe.matching.repository.FakeCoordinator;
import com.spe.matching.services.MatchingService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base for tests that run the whole app on one message at a time. Storage is a fake Coordinator,
 * RabbitMQ a recording publisher (the listener is not started), and time a clock the test moves.
 * All are shared and reset before each test.
 */
@SpringBootTest
@Import(TestBeans.class)
public abstract class MatchingFlowTest {

    protected static final String ORG = "organisation:tdr1w:o1";
    protected static final String ORG_2 = "organisation:tdr1w:o2";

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

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("app.coordinator.url", COORD::url);
        r.add("app.storage.retry-backoff", () -> "1ms");
        r.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false"); // tests hand messages in directly
        r.add("app.matching.supply-watch.enabled", () -> "false"); // tests run the watch by hand
    }

    @Autowired protected MatchingService matching;
    protected final World world = new World(COORD, CLOCK);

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

    protected String status(String requestId) {
        return (String) world.value(requestId).get("status");
    }

    protected long writes() {
        return COORD.requests.stream().filter(r -> r.method().equals("PUT")).count();
    }
}
