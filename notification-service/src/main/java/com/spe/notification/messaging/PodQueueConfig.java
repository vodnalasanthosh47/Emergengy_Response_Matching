package com.spe.notification.messaging;

import com.spe.notification.config.PodIdentity;
import com.spe.notification.models.messages.Notification;
import com.spe.notification.models.messages.TrackingFrame;
import com.spe.notification.services.EventStreamService;
import com.spe.notification.services.TrackingService;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * This replica's own queues (N1): notif.{podId} for events and track.{podId} for GPS frames.
 * Declared as beans, so RabbitMQ admin re-creates them on every new connection (they are
 * exclusive, so they vanish with the old one). Bindings are added as people connect.
 */
@Configuration
public class PodQueueConfig {

    private static final Logger log = LoggerFactory.getLogger(PodQueueConfig.class);

    @Bean
    public Declarables podQueues(PodIdentity pod) {
        return new Declarables(RabbitBrokerBindings.podQueue(pod.eventsQueue()), RabbitBrokerBindings.podQueue(pod.trackingQueue()));
    }

    /** N3: events for people connected here; acked once handed to their streams (or to push). */
    @Bean
    public SimpleMessageListenerContainer eventsContainer(ConnectionFactory cf, PodIdentity pod, EventStreamService events,
                                                          JsonMapper json, @Value("${spring.rabbitmq.listener.simple.auto-startup:true}") boolean autoStartup) {
        SimpleMessageListenerContainer c = container(cf, pod.eventsQueue(), AcknowledgeMode.AUTO, autoStartup);
        c.setMessageListener((Message m) -> read(json, m, Notification.class, events::deliver));
        return c;
    }

    /** N6: GPS frames for requests watched here; transient, so no acks at all. */
    @Bean
    public SimpleMessageListenerContainer trackingContainer(ConnectionFactory cf, PodIdentity pod, TrackingService tracking,
                                                            JsonMapper json, @Value("${spring.rabbitmq.listener.simple.auto-startup:true}") boolean autoStartup) {
        SimpleMessageListenerContainer c = container(cf, pod.trackingQueue(), AcknowledgeMode.NONE, autoStartup);
        c.setMessageListener((Message m) -> read(json, m, TrackingFrame.class, tracking::deliver));
        return c;
    }

    private static SimpleMessageListenerContainer container(ConnectionFactory cf, String queue, AcknowledgeMode ack, boolean autoStartup) {
        SimpleMessageListenerContainer c = new SimpleMessageListenerContainer(cf);
        c.setQueueNames(queue);
        c.setAcknowledgeMode(ack);
        c.setExclusive(true);
        c.setMissingQueuesFatal(false);
        c.setAutoStartup(autoStartup);
        return c;
    }

    /** A message that cannot be read is logged and dropped: it would never read better on a retry. */
    private static <T> void read(JsonMapper json, Message m, Class<T> type, Consumer<T> handler) {
        T value;
        try {
            value = json.readValue(m.getBody(), type);
        } catch (JacksonException e) {
            log.warn("unreadable {} dropped", type.getSimpleName());
            return;
        }
        handler.accept(value);
    }
}
