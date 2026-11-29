package com.spe.notification.messaging;

import com.spe.notification.config.PodIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.stereotype.Component;

/** BrokerBindings over RabbitMQ's management of queues and bindings (AmqpAdmin). */
@Component
public class RabbitBrokerBindings implements BrokerBindings {

    private static final Logger log = LoggerFactory.getLogger(RabbitBrokerBindings.class);

    private final AmqpAdmin admin;
    private final PodIdentity pod;

    public RabbitBrokerBindings(AmqpAdmin admin, PodIdentity pod) {
        this.admin = admin;
        this.pod = pod;
    }

    /**
     * The per-pod queues: not durable, exclusive to this replica's connection, deleted when it
     * goes. Nothing in them needs to survive the replica: clients recover with "resync".
     */
    public static Queue podQueue(String name) {
        return new Queue(name, false, true, true);
    }

    @Override
    public void bind(String queue, String exchange, String routingKey) {
        try {
            admin.declareBinding(binding(queue, exchange, routingKey));
        } catch (AmqpException e) {
            log.warn("bind {} → {} failed (restored when the broker is back): {}", routingKey, queue, e.getMessage());
        }
    }

    @Override
    public void unbind(String queue, String exchange, String routingKey) {
        try {
            admin.removeBinding(binding(queue, exchange, routingKey));
        } catch (AmqpException e) {
            log.warn("unbind {} → {} failed: {}", routingKey, queue, e.getMessage());
        }
    }

    @Override
    public void declarePodQueues() {
        try {
            admin.declareQueue(podQueue(pod.eventsQueue()));
            admin.declareQueue(podQueue(pod.trackingQueue()));
        } catch (AmqpException e) {
            log.warn("declaring this replica's queues failed: {}", e.getMessage());
        }
    }

    private static Binding binding(String queue, String exchange, String routingKey) {
        return new Binding(queue, Binding.DestinationType.QUEUE, exchange, routingKey, null);
    }
}
