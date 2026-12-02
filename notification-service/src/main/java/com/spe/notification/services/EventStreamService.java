package com.spe.notification.services;

import com.spe.notification.config.AppProperties;
import com.spe.notification.config.PodIdentity;
import com.spe.notification.messaging.BrokerBindings;
import com.spe.notification.messaging.Exchanges;
import com.spe.notification.messaging.MessagePublisher;
import com.spe.notification.messaging.PublishFailedException;
import com.spe.notification.models.messages.Notification;
import com.spe.notification.security.AuthUser;
import com.spe.notification.services.streams.SseSender;
import com.spe.notification.services.streams.Streams;
import com.spe.notification.services.streams.Subscriptions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Everyone's event stream (N2, N3). Opening one binds this replica's queue to the person's
 * routing key and starts with a "resync" (the app then re-reads its state: events are only
 * hints, the records are the truth). Each event arrives as
 * <pre>event: notification
 * data: {"event": "TASK_ASSIGNED", "payload": {...}, "at": "..."}</pre>
 * An event that finds nobody here (they left between routing and delivery) goes to the push
 * fallback instead.
 */
@Service
public class EventStreamService {

    public static final String NOTIFICATION_EVENT = "notification";
    public static final String RESYNC_EVENT = "resync";

    private static final Logger log = LoggerFactory.getLogger(EventStreamService.class);

    private final Subscriptions<String> people;
    private final MessagePublisher publisher;
    private final Duration timeout;

    public EventStreamService(BrokerBindings bindings, PodIdentity pod, MessagePublisher publisher, AppProperties props) {
        this.people = new Subscriptions<>(bindings, pod.eventsQueue(), Exchanges.NOTIFICATIONS, Exchanges::notifyKey);
        this.publisher = publisher;
        this.timeout = props.streams().streamTimeout();
    }

    /** Open event streams on this replica. */
    public int openStreams() {
        return people.openCount();
    }

    /** N2: GET /events. */
    public SseEmitter open(AuthUser user) {
        SseEmitter stream = Streams.open(people, user.role() + "." + user.id(), timeout);
        SseSender.event(List.of(stream), RESYNC_EVENT, Map.of());
        return stream;
    }

    /** N3: one event from this replica's queue. */
    public void deliver(Notification n) {
        List<SseEmitter> streams = people.get(n.recipientKey());
        if (streams.isEmpty()) {
            toPush(n);
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("event", n.event());
        data.put("payload", n.payload() == null ? Map.of() : n.payload());
        data.put("at", n.at());
        SseSender.event(streams, NOTIFICATION_EVENT, data);
    }

    /** After a broker outage events may have been missed: everyone re-reads their state. */
    public void resyncAll() {
        SseSender.event(people.all(), RESYNC_EVENT, Map.of());
    }

    public void rebindAll() {
        people.rebindAll();
    }

    /** Shutdown: every stream ends now, so apps reconnect elsewhere instead of waiting. */
    public void closeAll() {
        people.closeAll();
    }

    public void keepAlive() {
        SseSender.keepAlive(people.all());
    }

    /** How many people have a stream open here (for tests and logs). */
    public int connectedPeople() {
        return people.keys().size();
    }

    private void toPush(Notification n) {
        try {
            publisher.publish(Exchanges.DEFAULT, Exchanges.PUSH_QUEUE, n);
        } catch (PublishFailedException e) {
            log.warn("push fallback for {} to {} dropped: {}", n.event(), n.recipientKey(), e.getMessage());
        }
    }
}
