package com.spe.notification.messaging;

/** The broker is down or did not confirm the message. Callers decide whether that matters. */
public class PublishFailedException extends RuntimeException {
    public PublishFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
