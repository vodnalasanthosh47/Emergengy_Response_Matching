package com.spe.notification.services.streams;

import java.io.IOException;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Writes to SSE streams; a stream that can no longer be written to is closed (which unregisters it). */
public final class SseSender {

    private SseSender() {}

    /** A named event with a JSON body ("event: name\ndata: {...}"). */
    public static void event(List<SseEmitter> streams, String name, Object data) {
        streams.forEach(s -> send(s, SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON)));
    }

    /** An unnamed message ("data: {...}"), received by EventSource.onmessage. */
    public static void message(List<SseEmitter> streams, Object data) {
        streams.forEach(s -> send(s, SseEmitter.event().data(data, MediaType.APPLICATION_JSON)));
    }

    /** A comment line (": keep-alive"): keeps proxies from closing an idle stream; clients ignore it. */
    public static void keepAlive(List<SseEmitter> streams) {
        streams.forEach(s -> send(s, SseEmitter.event().comment("keep-alive")));
    }

    private static void send(SseEmitter stream, SseEmitter.SseEventBuilder event) {
        try {
            stream.send(event);
        } catch (IOException | IllegalStateException e) {
            stream.completeWithError(e); // client gone: its onError/onCompletion callback unregisters it
        }
    }
}
