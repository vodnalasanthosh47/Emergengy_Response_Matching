package com.spe.notification.services.streams;

import java.time.Duration;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Creates a stream that unregisters itself however it ends (closed by the client, timed out, failed). */
public final class Streams {

    private Streams() {}

    public static <K> SseEmitter open(Subscriptions<K> subs, K key, Duration timeout) {
        SseEmitter stream = new SseEmitter(timeout.toMillis());
        Runnable leave = () -> subs.remove(key, stream);
        stream.onCompletion(leave);
        stream.onTimeout(() -> {
            leave.run();
            stream.complete(); // the client's EventSource reconnects with a fresh ticket
        });
        stream.onError(e -> leave.run());
        subs.add(key, stream);
        return stream;
    }
}
