package com.spe.matching.messaging;

import com.spe.matching.exceptions.UnavailableException;
import com.spe.matching.models.messages.RequestMessage;
import com.spe.matching.services.MatchingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides what happens to one request.created message (M2): process it, then say whether the
 * listener should ack it or give it back to the broker. A failure never loses the message: it is
 * handed to the retry queue first, and only then acked.
 */
@Component
public class MatchingConsumer {

    /** What the listener does with the delivery. */
    public enum Outcome { ACK, REQUEUE }

    private static final Logger log = LoggerFactory.getLogger(MatchingConsumer.class);

    private final MatchingService matching;
    private final RetryRouter retries;
    private final JsonMapper json;

    public MatchingConsumer(MatchingService matching, RetryRouter retries, JsonMapper json) {
        this.matching = matching;
        this.retries = retries;
        this.json = json;
    }

    public Outcome handle(Message message) {
        RequestMessage msg = read(message);
        if (msg == null || msg.requestId() == null) {
            log.warn("unreadable message, parking it");
            return outcome(retries.park(message, "unreadable message"));
        }
        try {
            matching.process(msg.requestId());
            return Outcome.ACK;
        } catch (UnavailableException | PublishFailedException e) {
            log.warn("matching {} postponed: {}", msg.requestId(), e.getMessage());
            return outcome(retries.requeueLater(message, false, e));
        } catch (RuntimeException e) {
            log.error("matching {} failed", msg.requestId(), e);
            return outcome(retries.requeueLater(message, true, e));
        }
    }

    private RequestMessage read(Message message) {
        try {
            return json.readValue(message.getBody(), RequestMessage.class);
        } catch (JacksonException e) {
            return null;
        }
    }

    /** Ack only once the message is safely somewhere else; otherwise the broker redelivers it. */
    private static Outcome outcome(boolean handedOn) {
        return handedOn ? Outcome.ACK : Outcome.REQUEUE;
    }
}
