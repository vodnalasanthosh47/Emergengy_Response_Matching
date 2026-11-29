package com.spe.matching.services;

import com.spe.matching.messaging.MessagePublisher;
import com.spe.matching.messaging.PublishFailedException;
import com.spe.matching.messaging.Queues;
import com.spe.matching.services.domain.Times;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends events to people through the Notification Service (C6 notify). Best-effort: a dropped
 * notification is logged and never fails the match (clients re-read state when their stream
 * reconnects).
 */
@Service
public class EventService {

    public static final String USER = "user";
    public static final String VOLUNTEER = "volunteer";
    public static final String ORGANISATION = "organisation";

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    private final MessagePublisher publisher;
    private final Clock clock;

    public EventService(MessagePublisher publisher, Clock clock) {
        this.publisher = publisher;
        this.clock = clock;
    }

    /** One event for one person, routed by "notify.{recipientType}.{recipientId}". */
    public void notify(String recipientType, String recipientId, String event, Map<String, Object> payload) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("recipientType", recipientType);
        msg.put("recipientId", recipientId);
        msg.put("event", event);
        msg.put("payload", payload);
        msg.put("at", Times.now(clock));
        try {
            publisher.publish(Queues.NOTIFICATIONS_EXCHANGE, "notify." + recipientType + "." + recipientId, msg);
        } catch (PublishFailedException e) {
            log.warn("notification {} to {} dropped: {}", event, recipientId, e.getMessage());
        }
    }
}
