package com.spe.matching.services.domain;

import com.spe.matching.messaging.Queues;
import java.time.Duration;

/**
 * C7 MATCH_SCHEDULE: how long an unmatched request waits before the next try. Every try searches
 * outward ring by ring up to the widest area at once (MatchPlanner), so waiting is only for new
 * stock or volunteers to appear; the wait grows the longer nothing turns up.
 *
 * <pre>
 * attempts 0–2: retry after 30 s
 * attempts 3–5: retry after 2 min
 * attempts 6+ : retry after 5 min
 * </pre>
 *
 * New supply nearby cuts the wait short (SupplyWatch).
 *
 * @param retryQueue the delay queue an unmatched request waits in
 * @param delay      that queue's message TTL (deploy/rabbitmq/definitions.json)
 */
public record MatchSchedule(String retryQueue, Duration delay) {

    private static final MatchSchedule SOON = new MatchSchedule(Queues.RETRY_30S, Duration.ofSeconds(30));
    private static final MatchSchedule LATER = new MatchSchedule(Queues.RETRY_2M, Duration.ofMinutes(2));
    private static final MatchSchedule SLOWLY = new MatchSchedule(Queues.RETRY_5M, Duration.ofMinutes(5));

    public static MatchSchedule forAttempts(int attempts) {
        if (attempts <= 2) {
            return SOON;
        }
        return attempts <= 5 ? LATER : SLOWLY;
    }
}
