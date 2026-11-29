package com.spe.notification.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Ends every open stream as soon as the service starts shutting down, before the web server's
 * graceful shutdown begins. Otherwise each open stream counts as a request still running, and every
 * pod of a rolling update would wait out the whole shutdown timeout while its apps sit on a stream
 * that is about to die. Closed streams make the apps reconnect at once, to another replica.
 */
@Component
public class StreamShutdown {

    private static final Logger log = LoggerFactory.getLogger(StreamShutdown.class);

    private final EventStreamService events;
    private final TrackingService tracking;

    public StreamShutdown(EventStreamService events, TrackingService tracking) {
        this.events = events;
        this.tracking = tracking;
    }

    @EventListener(ContextClosedEvent.class)
    public void closeStreams() {
        log.info("shutting down: closing {} people's streams so they reconnect elsewhere", events.connectedPeople());
        events.closeAll();
        tracking.closeAll();
    }
}
