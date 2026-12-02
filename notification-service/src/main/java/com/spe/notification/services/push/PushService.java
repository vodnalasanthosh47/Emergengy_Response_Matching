package com.spe.notification.services.push;

import com.spe.notification.exceptions.NotFoundException;
import com.spe.notification.models.messages.Notification;
import com.spe.notification.models.records.PushTarget;
import com.spe.notification.repository.StorageRepository;
import com.spe.notification.services.domain.Keys;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The push fallback (N4): an event for someone with no open stream anywhere. One replica takes
 * each one off notification.push and sends a single push to the person's device. Best-effort: any
 * failure is logged and the event dropped (the app re-reads its state when opened). OTPs never go
 * into a push, since a lock screen shows it to anyone holding the phone.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private static final Set<String> SECRET_FIELDS = Set.of("pickup_otp", "delivery_otp");
    private static final Set<String> ACCOUNT_TYPES = Set.of("user", "volunteer", "organisation");

    private final StorageRepository storage;
    private final PushSender sender;
    private final MeterRegistry metrics;

    public PushService(StorageRepository storage, PushSender sender, MeterRegistry metrics) {
        this.storage = storage;
        this.sender = sender;
        this.metrics = metrics;
    }

    /** relieflink_push_total{outcome}: events for people with no open stream. */
    private void count(String outcome) {
        Counter.builder("relieflink.push").description("Push fallbacks for people who were offline")
                .tag("outcome", outcome).register(metrics).increment();
    }

    public void handle(Notification n) {
        if (n.recipientId() == null || !ACCOUNT_TYPES.contains(collectionOf(n.recipientId()))) {
            log.warn("push for {} dropped: not an account", n.recipientId());
            return;
        }
        String token;
        try {
            token = storage.get(n.recipientId(), PushTarget.class).value().pushToken();
        } catch (NotFoundException e) {
            return; // account deleted
        } catch (RuntimeException e) {
            log.warn("push for {} dropped: {}", n.recipientId(), e.getMessage());
            return;
        }
        if (token == null || token.isBlank()) {
            count("no_device");
            return; // no device registered
        }
        try {
            sender.send(token, PushMessages.title(n.event()), withoutSecrets(n));
            count("sent");
        } catch (RuntimeException e) {
            count("failed");
            log.warn("push for {} failed at the provider: {}", n.recipientId(), e.getMessage());
        }
    }

    private static Map<String, Object> withoutSecrets(Notification n) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("event", n.event());
        if (n.payload() != null) {
            n.payload().forEach((k, v) -> {
                if (!SECRET_FIELDS.contains(k)) {
                    data.put(k, v);
                }
            });
        }
        return data;
    }

    private static String collectionOf(String key) {
        try {
            return Keys.collectionOf(key);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
