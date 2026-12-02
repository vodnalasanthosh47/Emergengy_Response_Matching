package com.spe.matching.services;

import com.spe.matching.models.requests.EmergencyRequest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * What the matching dashboards and alerts read (Prometheus names in brackets):
 * <ul>
 *   <li>every attempt's outcome by request type: matched, no_match (retry scheduled) or
 *       unfulfilled (window over) [relieflink_match_attempts_total];</li>
 *   <li>time from the start of the search to MATCHED [relieflink_match_time_seconds].</li>
 * </ul>
 */
@Component
public class MatchMetrics {

    private final MeterRegistry registry;

    public MatchMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void matched(EmergencyRequest r) {
        attempt(r, "matched");
        if (r.getMatchingSince() != null && r.getMatchedAt() != null) {
            Timer.builder("relieflink.match.time")
                    .description("Time from the start of the search to MATCHED")
                    .tag("type", String.valueOf(r.getType()))
                    .publishPercentileHistogram()
                    .maximumExpectedValue(Duration.ofHours(2))
                    .register(registry)
                    .record(Duration.between(r.getMatchingSince(), r.getMatchedAt()));
        }
    }

    public void noMatch(EmergencyRequest r) {
        attempt(r, "no_match");
    }

    public void unfulfilled(EmergencyRequest r) {
        attempt(r, "unfulfilled");
    }

    private void attempt(EmergencyRequest r, String outcome) {
        Counter.builder("relieflink.match.attempts")
                .description("Matching attempts by outcome")
                .tag("type", String.valueOf(r.getType()))
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }
}
