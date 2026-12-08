package com.spe.matching.support;

import com.spe.matching.messaging.MessagePublisher;
import com.spe.matching.messaging.PublishFailedException;
import com.spe.matching.messaging.Queues;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for RabbitMQ: records every message, or fails like a broker that is down. */
public class RecordingPublisher implements MessagePublisher {

    public record Sent(String exchange, String routingKey, Map<String, Object> body, Map<String, Object> headers) {}

    public final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());
    public volatile boolean down;
    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    @SuppressWarnings("unchecked")
    public void publish(String exchange, String routingKey, Object body, Map<String, Object> headers) {
        if (down) {
            throw new PublishFailedException("broker down", null);
        }
        Map<String, Object> b = body instanceof byte[] raw ? Map.of("raw", new String(raw)) : json.convertValue(body, Map.class);
        sent.add(new Sent(exchange, routingKey, b, Map.copyOf(headers)));
    }

    public void reset() {
        sent.clear();
        down = false;
    }

    /** Messages sent straight to a queue (retry or dead). */
    /** Requests handed (back) to matching through requests.exchange. */
    public List<String> requeued() {
        return sent.stream().filter(s -> s.exchange().equals(Queues.REQUESTS_EXCHANGE))
                .map(s -> (String) s.body().get("request_id")).toList();
    }

    public List<Sent> toQueue(String queue) {
        return snapshot().stream().filter(s -> s.exchange().equals(Queues.DEFAULT_EXCHANGE) && s.routingKey().equals(queue)).toList();
    }

    /** Notifications with this event, as "type.id" of the recipient. */
    public List<String> notified(String event) {
        return notifications(event).stream().map(s -> s.routingKey().substring("notify.".length())).toList();
    }

    /** The payload of the only notification with this event. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> payloadOf(String event) {
        List<Sent> found = notifications(event);
        if (found.size() != 1) {
            throw new AssertionError("expected one " + event + ", got " + found.size());
        }
        return (Map<String, Object>) found.getFirst().body().get("payload");
    }

    public int notificationCount() {
        return (int) snapshot().stream().filter(s -> s.exchange().equals(Queues.NOTIFICATIONS_EXCHANGE)).count();
    }

    private List<Sent> notifications(String event) {
        return snapshot().stream()
                .filter(s -> s.exchange().equals(Queues.NOTIFICATIONS_EXCHANGE) && event.equals(s.body().get("event")))
                .toList();
    }

    private List<Sent> snapshot() {
        synchronized (sent) {
            return new ArrayList<>(sent);
        }
    }
}
