package com.spe.notification.messaging;

/**
 * Binds and unbinds this replica's own queues as people connect and leave. Failures (broker
 * down) are swallowed and logged: BrokerRecovery restores every binding when the broker is back.
 */
public interface BrokerBindings {

    void bind(String queue, String exchange, String routingKey);

    void unbind(String queue, String exchange, String routingKey);

    /** (Re)declares this replica's exclusive queues notif.{podId} and track.{podId}. */
    void declarePodQueues();
}
