package com.spe.matching.support;

import java.time.Clock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the clock and the broker with the shared test doubles of MatchingFlowTest. */
@TestConfiguration
class TestBeans {

    @Bean
    @Primary
    Clock testClock() {
        return MatchingFlowTest.CLOCK;
    }

    @Bean
    @Primary
    RecordingPublisher testPublisher() {
        return MatchingFlowTest.BROKER;
    }
}
