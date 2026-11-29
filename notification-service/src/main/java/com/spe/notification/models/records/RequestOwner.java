package com.spe.notification.models.records;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What this service needs from a request: whose it is (who may follow it live), and its status
 * (positions are shared only once the volunteer has accepted it).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RequestOwner(@JsonProperty("user_id") String userId, String status) {

    /** Accepted and not finished: the only time the volunteer's position is shared for it. */
    public boolean underway() {
        return "ACCEPTED".equals(status) || "IN_TRANSIT".equals(status);
    }
}
