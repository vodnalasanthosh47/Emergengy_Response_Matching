package com.spe.matching.messaging;

import java.util.Map;

/** Sends one message to the broker and waits until it is safely stored there. */
public interface MessagePublisher {

    /**
     * Publishes {@code body} as JSON (or as-is if it is a byte[]) with these headers. Throws
     * PublishFailedException if the broker did not confirm the message in time.
     */
    void publish(String exchange, String routingKey, Object body, Map<String, Object> headers);

    default void publish(String exchange, String routingKey, Object body) {
        publish(exchange, routingKey, body, Map.of());
    }
}
