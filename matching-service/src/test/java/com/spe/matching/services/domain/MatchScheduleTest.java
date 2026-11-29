package com.spe.matching.services.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.matching.messaging.Queues;
import org.junit.jupiter.api.Test;

class MatchScheduleTest {

    @Test
    void widensAndBacksOffAsAttemptsGrow() {
        assertThat(MatchSchedule.forAttempts(0)).isEqualTo(new MatchSchedule(1, Queues.RETRY_30S));
        assertThat(MatchSchedule.forAttempts(2).ring()).isEqualTo(1);
        assertThat(MatchSchedule.forAttempts(3)).isEqualTo(new MatchSchedule(2, Queues.RETRY_2M));
        assertThat(MatchSchedule.forAttempts(5).ring()).isEqualTo(2);
        assertThat(MatchSchedule.forAttempts(6)).isEqualTo(new MatchSchedule(3, Queues.RETRY_5M));
        assertThat(MatchSchedule.forAttempts(100).ring()).isEqualTo(3);
    }

    @Test
    void approximateReach() {
        assertThat(MatchSchedule.forAttempts(0).approxKm()).isEqualTo(15);
        assertThat(MatchSchedule.forAttempts(6).approxKm()).isEqualTo(35);
    }
}
