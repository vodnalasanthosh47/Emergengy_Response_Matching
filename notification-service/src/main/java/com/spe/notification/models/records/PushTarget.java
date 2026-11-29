package com.spe.notification.models.records;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Any account's device token for push notifications (set by the app through the Resource Service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PushTarget(String pushToken) {}
