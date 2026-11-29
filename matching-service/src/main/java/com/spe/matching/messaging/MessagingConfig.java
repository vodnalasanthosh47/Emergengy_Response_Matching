package com.spe.matching.messaging;

import java.util.List;
import java.util.Map;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * For local runs only (app.messaging.declare-topology=true): declares the exchanges and queues this
 * service uses, with the same arguments as the broker definitions file (ARCHITECTURE.md §2.7). In
 * a real deployment the definitions file creates them and this stays off.
 */
@Configuration
@ConditionalOnProperty(name = "app.messaging.declare-topology", havingValue = "true")
public class MessagingConfig {

    @Bean
    public Declarables matchingTopology() {
        DirectExchange requests = new DirectExchange(Queues.REQUESTS_EXCHANGE, true, false);
        Queue work = QueueBuilder.durable(Queues.MATCHING_REQUESTS).build();

        return new Declarables(List.<Declarable>of(
                requests,
                work,
                BindingBuilder.bind(work).to(requests).with(Queues.REQUEST_CREATED),
                retryQueue(Queues.RETRY_30S, 30_000),
                retryQueue(Queues.RETRY_2M, 120_000),
                retryQueue(Queues.RETRY_5M, 300_000),
                QueueBuilder.durable(Queues.DEAD).build(),
                new FanoutExchange(Queues.NOTIFICATIONS_UNROUTED, true, false),
                new TopicExchange(Queues.NOTIFICATIONS_EXCHANGE, true, false,
                        Map.of("alternate-exchange", Queues.NOTIFICATIONS_UNROUTED))));
    }

    /** Holds each message for {@code ttlMs}, then dead-letters it back onto request.created. */
    private static Queue retryQueue(String name, int ttlMs) {
        return QueueBuilder.durable(name)
                .ttl(ttlMs)
                .deadLetterExchange(Queues.REQUESTS_EXCHANGE)
                .deadLetterRoutingKey(Queues.REQUEST_CREATED)
                .build();
    }
}
