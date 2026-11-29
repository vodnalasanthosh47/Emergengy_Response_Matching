package com.spe.request.messaging;

/** Sends one message to the broker and waits until it is safely stored there. */
public interface MessagePublisher {

    /** Throws PublishFailedException if the broker did not confirm the message in time. */
    void publish(String exchange, String routingKey, Object body);
}
