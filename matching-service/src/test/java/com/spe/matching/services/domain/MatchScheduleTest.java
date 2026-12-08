package com.spe.matching.services.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.matching.messaging.Queues;
import org.junit.jupiter.api.Test;

class MatchScheduleTest {

    @Test
    void backsOffAsAttemptsGrow() {
        assertThat(MatchSchedule.forAttempts(0).retryQueue()).isEqualTo(Queues.RETRY_30S);
        assertThat(MatchSchedule.forAttempts(2).retryQueue()).isEqualTo(Queues.RETRY_30S);
        assertThat(MatchSchedule.forAttempts(3).retryQueue()).isEqualTo(Queues.RETRY_2M);
        assertThat(MatchSchedule.forAttempts(5).retryQueue()).isEqualTo(Queues.RETRY_2M);
        assertThat(MatchSchedule.forAttempts(6).retryQueue()).isEqualTo(Queues.RETRY_5M);
        assertThat(MatchSchedule.forAttempts(100).retryQueue()).isEqualTo(Queues.RETRY_5M);
    }
}
