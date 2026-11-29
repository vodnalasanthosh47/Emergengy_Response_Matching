package com.spe.matching.services.domain;

import com.spe.matching.messaging.Queues;

/**
 * C7 MATCH_SCHEDULE: the more often a request has failed to match, the wider the search and the
 * longer the wait before the next try.
 *
 * <pre>
 * attempts 0–2: ring 1 (3×3 cells ≈ 15 km), retry after 30 s
 * attempts 3–5: ring 2 (5×5 cells ≈ 25 km), retry after 2 min
 * attempts 6+ : ring 3 (7×7 cells ≈ 35 km), retry after 5 min
 * </pre>
 *
 * @param ring       how many cells out from the centre to search
 * @param retryQueue the delay queue an unmatched request waits in
 */
public record MatchSchedule(int ring, String retryQueue) {

    private static final MatchSchedule NEAR = new MatchSchedule(1, Queues.RETRY_30S);
    private static final MatchSchedule WIDER = new MatchSchedule(2, Queues.RETRY_2M);
    private static final MatchSchedule WIDEST = new MatchSchedule(3, Queues.RETRY_5M);

    public static MatchSchedule forAttempts(int attempts) {
        if (attempts <= 2) {
            return NEAR;
        }
        return attempts <= 5 ? WIDER : WIDEST;
    }

    /** Roughly how far the search reaches, for the user's "search widened" message. */
    public int approxKm() {
        return 5 * (2 * ring + 1);
    }
}
