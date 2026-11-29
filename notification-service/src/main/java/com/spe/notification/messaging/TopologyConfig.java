package com.spe.notification.messaging;

import java.util.Map;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * For local runs only (app.messaging.declare-topology=true): the shared exchanges and the push
 * queue, with the same arguments as the broker definitions file (ARCHITECTURE.md §2.7). In a
 * real deployment the definitions file creates them and this stays off.
 */
@Configuration
@ConditionalOnProperty(name = "app.messaging.declare-topology", havingValue = "true")
public class TopologyConfig {

    @Bean
    public Declarables sharedTopology() {
        FanoutExchange unrouted = new FanoutExchange(Exchanges.NOTIFICATIONS_UNROUTED, true, false);
        Queue push = QueueBuilder.durable(Exchanges.PUSH_QUEUE).build();
        return new Declarables(
                unrouted,
                push,
                BindingBuilder.bind(push).to(unrouted),
                new TopicExchange(Exchanges.NOTIFICATIONS, true, false, Map.of("alternate-exchange", Exchanges.NOTIFICATIONS_UNROUTED)),
                new TopicExchange(Exchanges.LIVE_TRACKING, true, false));
    }
}
