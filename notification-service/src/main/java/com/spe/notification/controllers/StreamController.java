package com.spe.notification.controllers;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.security.AuthUser;
import com.spe.notification.security.JsonErrorWriter;
import com.spe.notification.security.StreamAuthenticator;
import com.spe.notification.services.EventStreamService;
import com.spe.notification.services.Scopes;
import com.spe.notification.services.TrackingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The SSE streams: GET /events (N2, anyone) and GET /tracking/{requestId}/stream (N6, the
 * request's owner). A refused stream gets a plain JSON error; an EventSource sees it as a failed
 * connection, and the app then fetches a fresh ticket.
 */
@RestController
public class StreamController {

    private final StreamAuthenticator auth;
    private final EventStreamService events;
    private final TrackingService tracking;
    private final JsonErrorWriter errors;

    public StreamController(StreamAuthenticator auth, EventStreamService events, TrackingService tracking, JsonErrorWriter errors) {
        this.auth = auth;
        this.events = events;
        this.tracking = tracking;
        this.errors = errors;
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(HttpServletRequest request, HttpServletResponse response) throws IOException {
        return orError(response, () -> events.open(auth.authenticate(request, Scopes.EVENTS, List.of())));
    }

    @GetMapping(path = "/tracking/{requestId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter tracking(@PathVariable String requestId, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return orError(response, () -> {
            AuthUser user = auth.authenticate(request, Scopes.tracking(requestId), List.of(AuthUser.USER));
            return tracking.open(user, requestId);
        });
    }

    /**
     * Errors are written directly: the client asked for text/event-stream, so the usual JSON error
     * handler could not answer it with JSON.
     */
    private SseEmitter orError(HttpServletResponse response, Supplier<SseEmitter> open) throws IOException {
        try {
            return open.get();
        } catch (ApiException e) {
            errors.write(response, e.getStatus().value(), e.getMessage());
            return null;
        }
    }
}
