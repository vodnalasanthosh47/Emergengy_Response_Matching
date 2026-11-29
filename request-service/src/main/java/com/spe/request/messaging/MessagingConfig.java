package com.spe.request.messaging;

import java.util.Map;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * For local runs only (app.messaging.declare-exchanges=true): declares the exchanges this service
 * publishes to, with the same arguments as the broker definitions file. In a real deployment the
 * definitions file creates them and this stays off.
 */
@Configuration
@ConditionalOnProperty(name = "app.messaging.declare-exchanges", havingValue = "true")
public class MessagingConfig {

    @Bean
    public Declarables exchanges() {
        return new Declarables(
                new DirectExchange(Exchanges.REQUESTS, true, false),
                new FanoutExchange(Exchanges.NOTIFICATIONS_UNROUTED, true, false),
                new TopicExchange(Exchanges.NOTIFICATIONS, true, false,
                        Map.of("alternate-exchange", Exchanges.NOTIFICATIONS_UNROUTED)));
    }
}
