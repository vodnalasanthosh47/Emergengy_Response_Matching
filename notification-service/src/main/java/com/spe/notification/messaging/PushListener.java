package com.spe.notification.messaging;

import com.spe.notification.models.messages.Notification;
import com.spe.notification.services.push.PushService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * N4: events nobody was connected for. notification.push is shared, so the replicas compete for
 * its messages and each event is pushed once. Every outcome acks (best-effort channel).
 */
@Component
public class PushListener {

    private static final Logger log = LoggerFactory.getLogger(PushListener.class);

    private final PushService push;
    private final JsonMapper json;

    public PushListener(PushService push, JsonMapper json) {
        this.push = push;
        this.json = json;
    }

    @RabbitListener(queues = Exchanges.PUSH_QUEUE, ackMode = "AUTO")
    public void onMessage(Message message) {
        try {
            push.handle(json.readValue(message.getBody(), Notification.class));
        } catch (JacksonException e) {
            log.warn("unreadable push message dropped");
        }
    }
}
