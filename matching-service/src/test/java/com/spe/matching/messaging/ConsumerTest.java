package com.spe.matching.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.rabbitmq.client.Channel;
import com.spe.matching.exceptions.UnavailableException;
import com.spe.matching.repository.TestProps;
import com.spe.matching.services.MatchingService;
import com.spe.matching.support.RecordingPublisher;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.json.JsonMapper;

/** M2 + M10: what happens to a message when processing succeeds, fails, or cannot be handed on. */
class ConsumerTest {

    static final String BODY = "{\"request_id\":\"request:ab12cd34:q1\",\"type\":\"WATER\",\"geoCell\":\"tdr1w\"}";

    final MatchingService matching = mock(MatchingService.class);
    final RecordingPublisher broker = new RecordingPublisher();
    final RetryRouter retries = new RetryRouter(broker, TestProps.defaults());
    final MatchingConsumer consumer = new MatchingConsumer(matching, retries, JsonMapper.builder().build());

    static Message message(String body, Integer errors) {
        MessageProperties p = new MessageProperties();
        p.setDeliveryTag(7);
        if (errors != null) {
            p.setHeader(Queues.ERRORS_HEADER, errors);
        }
        return new Message(body.getBytes(StandardCharsets.UTF_8), p);
    }

    @Test
    void processedMessagesAreAcked() {
        assertThat(consumer.handle(message(BODY, null))).isEqualTo(MatchingConsumer.Outcome.ACK);
        verify(matching).process("request:ab12cd34:q1");
        assertThat(broker.sent).isEmpty();
    }

    /** Storage down is not the message's fault: retry in 30 s without counting an error, however often. */
    @Test
    void storageTroubleRetriesWithoutCounting() {
        doThrow(new UnavailableException("storage unavailable")).when(matching).process(anyString());

        assertThat(consumer.handle(message(BODY, 4))).isEqualTo(MatchingConsumer.Outcome.ACK);

        assertThat(broker.toQueue(Queues.RETRY_30S)).singleElement().satisfies(m -> {
            assertThat(m.headers()).containsEntry(Queues.ERRORS_HEADER, 4);
            assertThat(m.body()).containsEntry("raw", BODY); // the original bytes, unchanged
        });
    }

    @Test
    void failuresAreCountedAndParkedAfterFive() {
        doThrow(new IllegalStateException("boom")).when(matching).process(anyString());

        consumer.handle(message(BODY, null));
        assertThat(broker.toQueue(Queues.RETRY_30S)).singleElement()
                .satisfies(m -> assertThat(m.headers()).containsEntry(Queues.ERRORS_HEADER, 1));

        assertThat(consumer.handle(message(BODY, 4))).isEqualTo(MatchingConsumer.Outcome.ACK);
        assertThat(broker.toQueue(Queues.DEAD)).singleElement().satisfies(m -> assertThat(m.headers())
                .containsEntry(Queues.ERRORS_HEADER, 5)
                .containsEntry(Queues.LAST_ERROR_HEADER, "java.lang.IllegalStateException: boom"));
    }

    @Test
    void unreadableMessagesGoStraightToTheDeadQueue() {
        assertThat(consumer.handle(message("not json", null))).isEqualTo(MatchingConsumer.Outcome.ACK);
        assertThat(consumer.handle(message("{\"type\":\"WATER\"}", null))).isEqualTo(MatchingConsumer.Outcome.ACK);
        assertThat(broker.toQueue(Queues.DEAD)).hasSize(2);
        verifyNoInteractions(matching);
    }

    /** If the retry cannot be published either, the message must stay with the broker. */
    @Test
    void neverAcksAMessageItCouldNotHandOn() {
        doThrow(new PublishFailedException("broker down", null)).when(matching).process(anyString());
        broker.down = true;
        assertThat(consumer.handle(message(BODY, null))).isEqualTo(MatchingConsumer.Outcome.REQUEUE);
    }

    @Test
    void theListenerAcksOrRequeuesOnTheChannel() throws Exception {
        Channel channel = mock(Channel.class);
        MatchingListener listener = new MatchingListener(consumer);

        listener.onMessage(message(BODY, null), channel);
        verify(channel).basicAck(7, false);

        doThrow(new IllegalStateException("boom")).when(matching).process(anyString());
        broker.down = true;
        listener.onMessage(message(BODY, null), channel);
        verify(channel).basicNack(7, false, true);
    }
}
