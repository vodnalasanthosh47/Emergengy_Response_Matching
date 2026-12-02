package com.spe.notification.services;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/** relieflink_streams_open{kind}: event and tracking streams open on this replica. */
@Component
public class StreamMetrics implements MeterBinder {

    private final EventStreamService events;
    private final TrackingService tracking;

    public StreamMetrics(EventStreamService events, TrackingService tracking) {
        this.events = events;
        this.tracking = tracking;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("relieflink.streams.open", events, EventStreamService::openStreams)
                .description("SSE streams open on this replica").tag("kind", "events").register(registry);
        Gauge.builder("relieflink.streams.open", tracking, TrackingService::openStreams)
                .description("SSE streams open on this replica").tag("kind", "tracking").register(registry);
    }
}
