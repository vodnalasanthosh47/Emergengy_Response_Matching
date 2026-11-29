package com.spe.request.messaging;

import com.spe.request.config.AppProperties;
import com.spe.request.config.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes JSON messages with publisher confirms (C6 mq.publish): persistent, tagged with the
 * request's X-Request-Id as correlation ID, and only counted as sent once the broker confirms.
 */
@Component
public class RabbitMessagePublisher implements MessagePublisher {

    private final RabbitTemplate rabbit;
    private final JsonMapper json;
    private final long confirmTimeoutMs;

    public RabbitMessagePublisher(RabbitTemplate rabbit, JsonMapper json, AppProperties props) {
        this.rabbit = rabbit;
        this.json = json;
        this.confirmTimeoutMs = props.messaging().confirmTimeout().toMillis();
    }

    @Override
    public void publish(String exchange, String routingKey, Object body) {
        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setCorrelationId(MDC.get(RequestIdFilter.MDC_KEY));
        Message message = new Message(json.writeValueAsBytes(body), props);
        try {
            rabbit.invoke(ops -> {
                ops.send(exchange, routingKey, message);
                ops.waitForConfirmsOrDie(confirmTimeoutMs);
                return null;
            });
        } catch (AmqpException e) {
            throw new PublishFailedException("publish to " + exchange + " failed", e);
        }
    }
}
