package com.spe.request.repository;

import com.spe.request.config.AppProperties;
import java.time.Duration;

/** Settings for tests that build beans by hand. */
public final class TestProps {

    private TestProps() {}

    public static AppProperties forCoordinator(String url, String token) {
        return new AppProperties(
                new AppProperties.Coordinator(url, token, Duration.ofSeconds(10)), // generous: a busy CI machine can stall a call
                new AppProperties.Jwt("x".repeat(32), Duration.ofSeconds(60)),
                new AppProperties.Storage(5, Duration.ofMillis(1), 200),
                new AppProperties.Messaging(3, Duration.ofSeconds(2), false),
                new AppProperties.Otp(6, 5, Duration.ofMinutes(15)),
                new AppProperties.Maintenance(false, Duration.ofSeconds(60), Duration.ofMinutes(10), Duration.ofMinutes(1),
                        Duration.ofMinutes(10), Duration.ofHours(2), Duration.ofHours(6), Duration.ofHours(12)),
                new AppProperties.Rides(false, Duration.ofSeconds(5)));
    }
}
