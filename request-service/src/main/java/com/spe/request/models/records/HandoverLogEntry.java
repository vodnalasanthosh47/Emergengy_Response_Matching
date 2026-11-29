package com.spe.request.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/** One handover from a resource: stock picked up by a volunteer, or beds taken at check-in. */
public record HandoverLogEntry(@JsonProperty("request_id") String requestId, double quantity, Instant at) {}
