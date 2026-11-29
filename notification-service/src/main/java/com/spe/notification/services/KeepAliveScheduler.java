package com.spe.notification.services;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every KEEP_ALIVE (15 s) a comment line on every open stream, so idle proxies keep them open (N2). */
@Component
public class KeepAliveScheduler {

    private final EventStreamService events;
    private final TrackingService tracking;

    public KeepAliveScheduler(EventStreamService events, TrackingService tracking) {
        this.events = events;
        this.tracking = tracking;
    }

    @Scheduled(fixedDelayString = "${app.streams.keep-alive}", initialDelayString = "${app.streams.keep-alive}")
    public void ping() {
        events.keepAlive();
        tracking.keepAlive();
    }
}
