package com.spe.notification.models.messages;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** What the volunteer app sends over the GPS WebSocket: a position, and the task it is for (if any). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GpsFrame(@JsonProperty("request_id") String requestId, Double lat, Double lng) {

    public boolean valid() {
        return lat != null && lng != null && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }
}
