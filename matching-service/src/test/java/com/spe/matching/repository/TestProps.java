package com.spe.matching.repository;

import com.spe.matching.config.AppProperties;
import java.time.Duration;

/** Settings for tests that build beans by hand. */
public final class TestProps {

    private TestProps() {}

    public static AppProperties forCoordinator(String url, String token) {
        return new AppProperties(
                new AppProperties.Coordinator(url, token, Duration.ofSeconds(10)), // generous: a busy CI machine can stall a call
                new AppProperties.Storage(5, Duration.ofMillis(1), 200),
                new AppProperties.Messaging(Duration.ofSeconds(2), 5, false),
                new AppProperties.Matching(Duration.ofHours(2), Duration.ofMinutes(15), 3, 4, 6,
                        new AppProperties.SupplyWatch(false, Duration.ofSeconds(5), Duration.ofSeconds(15))));
    }

    public static AppProperties defaults() {
        return forCoordinator("http://unused", "t");
    }
}
