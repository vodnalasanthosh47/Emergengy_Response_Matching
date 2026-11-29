package com.spe.notification.services.push;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * The push sender used until a real provider is configured: it logs what would be sent (never
 * the device token in full). Replace it by defining another PushSender bean, e.g. one calling
 * Firebase Cloud Messaging with the project's service-account credentials.
 */
@Component
@ConditionalOnMissingBean(value = PushSender.class, ignored = LoggingPushSender.class)
public class LoggingPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingPushSender.class);

    @Override
    public void send(String pushToken, String title, Map<String, Object> data) {
        String device = pushToken.length() <= 6 ? "***" : pushToken.substring(0, 6) + "…";
        log.info("push to {}: {} {}", device, title, data);
    }
}
