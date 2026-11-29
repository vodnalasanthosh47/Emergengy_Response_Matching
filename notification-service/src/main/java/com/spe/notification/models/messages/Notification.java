package com.spe.notification.models.messages;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;

/**
 * An event for one person, as the other services publish it on notification.exchange
 * (C6 notify) with routing key "notify.{recipientType}.{recipientId}".
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Notification(String recipientType,
                           String recipientId,
                           String event,
                           Map<String, Object> payload,
                           String at) {

    /** "volunteer.<id>": whose connections should get it. */
    public String recipientKey() {
        return recipientType + "." + recipientId;
    }
}
