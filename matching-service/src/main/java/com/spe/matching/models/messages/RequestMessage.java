package com.spe.matching.models.messages;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A request.created message (from the Request Service, or back from a retry queue). Only the ID
 * matters: the request itself is always re-read from storage, so a stale message is harmless.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RequestMessage(@JsonProperty("request_id") String requestId,
                             String type,
                             String geoCell) {}
