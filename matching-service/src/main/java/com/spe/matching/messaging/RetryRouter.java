package com.spe.matching.messaging;

import com.spe.matching.config.AppProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Component;

/**
 * Hands on a message that could not be processed now (M10). It goes to matching.retry.30s and
 * comes back 30 s later; after maxMessageErrors real failures it is parked in matching.dead.
 * Returns false if the broker would not take it, so the caller must not ack the original.
 */
@Component
public class RetryRouter {

    private static final Logger log = LoggerFactory.getLogger(RetryRouter.class);
    private static final int MAX_ERROR_TEXT = 500;

    private final MessagePublisher publisher;
    private final int maxErrors;

    public RetryRouter(MessagePublisher publisher, AppProperties props) {
        this.publisher = publisher;
        this.maxErrors = props.messaging().maxMessageErrors();
    }

    /**
     * @param countError false for transient trouble (storage or broker unavailable), which may
     *                   last a while and must never send a message to the dead queue
     */
    public boolean requeueLater(Message message, boolean countError, Exception cause) {
        int errors = errorsOf(message) + (countError ? 1 : 0);
        if (errors >= maxErrors) {
            log.error("message failed {} times, parking it in {}", errors, Queues.DEAD);
            return send(Queues.DEAD, message, errors, cause.toString());
        }
        return send(Queues.RETRY_30S, message, errors, null);
    }

    /** A message that can never be processed (not even readable) goes straight to the dead queue. */
    public boolean park(Message message, String reason) {
        return send(Queues.DEAD, message, errorsOf(message), reason);
    }

    private boolean send(String queue, Message original, int errors, String lastError) {
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put(Queues.ERRORS_HEADER, errors);
        if (lastError != null) {
            headers.put(Queues.LAST_ERROR_HEADER, lastError.length() > MAX_ERROR_TEXT
                    ? lastError.substring(0, MAX_ERROR_TEXT) : lastError);
        }
        try {
            publisher.publish(Queues.DEFAULT_EXCHANGE, queue, original.getBody(), headers);
            return true;
        } catch (PublishFailedException e) {
            log.warn("could not hand the message on to {}: {}", queue, e.getMessage());
            return false;
        }
    }

    private static int errorsOf(Message message) {
        Object n = message.getMessageProperties().getHeaders().get(Queues.ERRORS_HEADER);
        return n instanceof Number num ? num.intValue() : 0;
    }
}
