package com.spe.notification.services;

import com.spe.notification.config.AppProperties;
import com.spe.notification.config.PodIdentity;
import com.spe.notification.messaging.BrokerBindings;
import com.spe.notification.messaging.Exchanges;
import com.spe.notification.models.messages.TrackingFrame;
import com.spe.notification.security.AuthUser;
import com.spe.notification.services.streams.SseSender;
import com.spe.notification.services.streams.Streams;
import com.spe.notification.services.streams.Subscriptions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Users watching their request live (N6). The first viewer of a request on this replica binds
 * track.{podId} to "tracking.{request_id}"; each GPS frame from the volunteer (published by
 * whichever replica holds their WebSocket) is passed on as {"lat", "lng", "at"}. Nothing is stored.
 */
@Service
public class TrackingService {

    private final Subscriptions<String> viewers;
    private final RequestAccess access;
    private final Duration timeout;

    public TrackingService(BrokerBindings bindings, PodIdentity pod, RequestAccess access, AppProperties props) {
        this.viewers = new Subscriptions<>(bindings, pod.trackingQueue(), Exchanges.LIVE_TRACKING, Exchanges::trackingKey);
        this.access = access;
        this.timeout = props.streams().streamTimeout();
    }

    /** Open tracking streams on this replica. */
    public int openStreams() {
        return viewers.openCount();
    }

    /** GET /tracking/{requestId}/stream: ownership was checked for the ticket, and is checked again here. */
    public SseEmitter open(AuthUser user, String requestId) {
        access.requireOwner(user, requestId);
        return Streams.open(viewers, requestId, timeout);
    }

    public void deliver(TrackingFrame f) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lat", f.lat());
        data.put("lng", f.lng());
        data.put("at", f.at());
        SseSender.message(viewers.get(f.requestId()), data);
    }

    public void rebindAll() {
        viewers.rebindAll();
    }

    /** Shutdown: every stream ends now, so apps reconnect elsewhere instead of waiting. */
    public void closeAll() {
        viewers.closeAll();
    }

    public void keepAlive() {
        SseSender.keepAlive(viewers.all());
    }
}
