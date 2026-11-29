package com.spe.matching.messaging;

import com.rabbitmq.client.Channel;
import com.spe.matching.config.Correlation;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * The RabbitMQ entry point (M1): consumes matching.requests with manual acks and a bounded
 * prefetch (application.yml). Each message runs with its correlation ID in the logging context, so
 * this service's logs and its calls to the Coordinator line up with the Request Service's.
 */
@Component
public class MatchingListener {

    private final MatchingConsumer consumer;

    public MatchingListener(MatchingConsumer consumer) {
        this.consumer = consumer;
    }

    @RabbitListener(queues = Queues.MATCHING_REQUESTS)
    public void onMessage(Message message, Channel channel) throws IOException {
        String cid = message.getMessageProperties().getCorrelationId();
        MDC.put(Correlation.MDC_KEY, cid != null ? cid : UUID.randomUUID().toString());
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            if (consumer.handle(message) == MatchingConsumer.Outcome.ACK) {
                channel.basicAck(tag, false);
            } else {
                channel.basicNack(tag, false, true);
            }
        } finally {
            MDC.remove(Correlation.MDC_KEY);
        }
    }
}
