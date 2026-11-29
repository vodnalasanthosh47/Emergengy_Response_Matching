package com.spe.request.support;

import com.spe.request.messaging.Exchanges;
import com.spe.request.messaging.MessagePublisher;
import com.spe.request.messaging.PublishFailedException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for RabbitMQ: records every message, or fails like a broker that is down. */
public class RecordingPublisher implements MessagePublisher {

    public record Sent(String exchange, String routingKey, Map<String, Object> body) {}

    public final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());
    public volatile boolean down;
    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    @SuppressWarnings("unchecked")
    public void publish(String exchange, String routingKey, Object body) {
        if (down) {
            throw new PublishFailedException("broker down", null);
        }
        sent.add(new Sent(exchange, routingKey, json.convertValue(body, Map.class)));
    }

    public void reset() {
        sent.clear();
        down = false;
    }

    /** IDs of the requests handed to the Matching Service, in order. */
    public List<Object> created() {
        return snapshot().stream().filter(s -> s.exchange().equals(Exchanges.REQUESTS))
                .map(s -> s.body().get("request_id")).toList();
    }

    /** Routing keys ("notify.user.<id>") of the notifications with this event. */
    public List<String> notified(String event) {
        return snapshot().stream().filter(s -> s.exchange().equals(Exchanges.NOTIFICATIONS) && event.equals(s.body().get("event")))
                .map(Sent::routingKey).toList();
    }

    private List<Sent> snapshot() {
        synchronized (sent) {
            return new ArrayList<>(sent);
        }
    }
}
