package com.spe.notification.support;

import com.spe.notification.messaging.MessagePublisher;
import com.spe.notification.messaging.PublishFailedException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for RabbitMQ publishing: records every message and whether it was persistent. */
public class RecordingPublisher implements MessagePublisher {

    public record Sent(String exchange, String routingKey, Map<String, Object> body, boolean persistent) {}

    public final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());
    public volatile boolean down;
    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    public void publish(String exchange, String routingKey, Object body) {
        record(exchange, routingKey, body, true);
    }

    @Override
    public void publishTransient(String exchange, String routingKey, Object body) {
        record(exchange, routingKey, body, false);
    }

    @SuppressWarnings("unchecked")
    private void record(String exchange, String routingKey, Object body, boolean persistent) {
        if (down) {
            throw new PublishFailedException("broker down", null);
        }
        sent.add(new Sent(exchange, routingKey, json.convertValue(body, Map.class), persistent));
    }

    public List<Sent> to(String routingKey) {
        synchronized (sent) {
            return sent.stream().filter(s -> s.routingKey().equals(routingKey)).toList();
        }
    }
}
