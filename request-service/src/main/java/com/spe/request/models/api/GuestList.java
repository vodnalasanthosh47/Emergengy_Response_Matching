package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

/**
 * GET /handovers/guests: who is checked in at the caller's shelters right now, oldest first.
 * partial: a shard could not answer, so some guests may be missing.
 */
public record GuestList(List<Guest> guests, boolean partial) {

    /** One checked-in booking: how many beds it holds, since when, and who to contact. */
    public record Guest(@JsonProperty("request_id") String requestId,
                        @JsonProperty("resource_id") String resourceId,
                        double beds,
                        Instant checkedInAt,
                        Handover.Contact guest) {}
}
