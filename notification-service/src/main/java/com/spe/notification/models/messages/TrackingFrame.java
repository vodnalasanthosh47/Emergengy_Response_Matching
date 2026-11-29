package com.spe.notification.models.messages;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/** A volunteer's position on one request, passed between replicas on live_tracking.exchange (never stored). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TrackingFrame(@JsonProperty("volunteer_id") String volunteerId,
                            @JsonProperty("request_id") String requestId,
                            double lat,
                            double lng,
                            Instant at) {}
