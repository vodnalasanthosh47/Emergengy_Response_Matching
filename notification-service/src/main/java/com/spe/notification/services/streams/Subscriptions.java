package com.spe.notification.services.streams;

import com.spe.notification.messaging.BrokerBindings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The open streams on this replica, grouped by key (a person, or a request being tracked), and
 * the broker binding that brings their messages here (N1, N2, N6). The first stream for a key
 * binds this replica's queue to the key's routing key; the last one to close unbinds it.
 *
 * <p>One lock covers both the map and the bind/unbind calls, so a disconnect racing a reconnect for
 * the same person can never leave them connected but unbound. Sending happens outside the lock,
 * on a copy of the list.
 */
public class Subscriptions<K> {

    private final Map<K, Set<SseEmitter>> streams = new HashMap<>();
    private final BrokerBindings bindings;
    private final String queue;
    private final String exchange;
    private final Function<K, String> routingKey;

    public Subscriptions(BrokerBindings bindings, String queue, String exchange, Function<K, String> routingKey) {
        this.bindings = bindings;
        this.queue = queue;
        this.exchange = exchange;
        this.routingKey = routingKey;
    }

    public synchronized void add(K key, SseEmitter stream) {
        Set<SseEmitter> set = streams.computeIfAbsent(key, k -> new LinkedHashSet<>());
        set.add(stream);
        if (set.size() == 1) {
            bindings.bind(queue, exchange, routingKey.apply(key));
        }
    }

    /** Safe to call more than once for the same stream (completion, timeout and error all call it). */
    public synchronized void remove(K key, SseEmitter stream) {
        Set<SseEmitter> set = streams.get(key);
        if (set == null || !set.remove(stream)) {
            return;
        }
        if (set.isEmpty()) {
            streams.remove(key);
            bindings.unbind(queue, exchange, routingKey.apply(key));
        }
    }

    public synchronized List<SseEmitter> get(K key) {
        Set<SseEmitter> set = streams.get(key);
        return set == null ? List.of() : new ArrayList<>(set);
    }

    public synchronized List<SseEmitter> all() {
        List<SseEmitter> out = new ArrayList<>();
        streams.values().forEach(out::addAll);
        return out;
    }

    /** How many streams are open here (for the relieflink_streams_open gauge). */
    public synchronized int openCount() {
        return streams.values().stream().mapToInt(Set::size).sum();
    }

    public synchronized Set<K> keys() {
        return Set.copyOf(streams.keySet());
    }

    /** After a broker reconnect: the exclusive queue was recreated empty, so bind every key again. */
    public synchronized void rebindAll() {
        streams.keySet().forEach(k -> bindings.bind(queue, exchange, routingKey.apply(k)));
    }

    /**
     * Ends every stream (shutdown). Each one's completion callback unregisters it as usual; the
     * clients' EventSource reconnects, landing on another replica.
     */
    public void closeAll() {
        all().forEach(SseEmitter::complete);
    }
}
