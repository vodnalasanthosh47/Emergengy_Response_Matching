package com.spe.request.services;

import com.spe.request.models.requests.EmergencyRequest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * What the request dashboards and alerts read (Prometheus names in brackets):
 * <ul>
 *   <li>requests received, by type [relieflink_requests_received_total]. Not "created": the
 *       Prometheus client reserves the _created suffix;</li>
 *   <li>requests finished, by type and status: COMPLETED or CANCELLED
 *       [relieflink_requests_finished_total];</li>
 *   <li>refused pickup and delivery codes: wrong, or locked after too many wrong ones
 *       [relieflink_otp_rejected_total]. A burst suggests someone guessing codes.</li>
 * </ul>
 */
@Component
public class RequestMetrics {

    private final MeterRegistry registry;

    public RequestMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void created(EmergencyRequest r) {
        Counter.builder("relieflink.requests.received")
                .description("Requests received")
                .tag("type", String.valueOf(r.getType()))
                .register(registry)
                .increment();
    }

    public void finished(EmergencyRequest r, String status) {
        Counter.builder("relieflink.requests.finished")
                .description("Requests completed or cancelled")
                .tag("type", String.valueOf(r.getType()))
                .tag("status", status)
                .register(registry)
                .increment();
    }

    public void otpRejected(OtpService.Field field, String reason) {
        Counter.builder("relieflink.otp.rejected")
                .description("Pickup and delivery codes refused")
                .tag("code", field.name().toLowerCase())
                .tag("reason", reason)
                .register(registry)
                .increment();
    }
}
