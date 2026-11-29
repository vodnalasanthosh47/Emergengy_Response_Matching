package com.spe.notification.messaging;

/** Sends messages to the broker. */
public interface MessagePublisher {

    /** Persistent, and waits for the broker's confirm. PublishFailedException if it does not come. */
    void publish(String exchange, String routingKey, Object body);

    /**
     * Fire-and-forget and not persisted: for live GPS frames, where the next frame replaces a lost
     * one. PublishFailedException only if the broker cannot be reached at all.
     */
    void publishTransient(String exchange, String routingKey, Object body);
}
