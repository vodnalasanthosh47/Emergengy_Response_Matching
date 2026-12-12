package com.spe.notification.repository;

import com.spe.notification.config.AppProperties;
import java.time.Duration;
import java.util.List;

/** Settings for tests that build beans by hand. */
public final class TestProps {

    private TestProps() {}

    public static AppProperties forCoordinator(String url, String token) {
        return new AppProperties("test-pod",
                new AppProperties.Coordinator(url, token, Duration.ofSeconds(10)), // generous: a busy CI machine can stall a call
                new AppProperties.Jwt("x".repeat(32), Duration.ofSeconds(60), Duration.ofSeconds(30)),
                new AppProperties.Storage(5, Duration.ofMillis(1), 200),
                new AppProperties.Messaging(Duration.ofSeconds(2), false),
                new AppProperties.Streams(Duration.ofSeconds(15), Duration.ofMinutes(55), Duration.ofSeconds(60), List.of("*")));
    }
}
