package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.enums.RequestType;
import java.time.Instant;

/**
 * One handover an organisation has to do: hand goods to a volunteer (PICKUP) or check a user into
 * a shelter (CHECKIN).
 *
 * @param ready     whether the handover can be confirmed now (a pickup needs the volunteer to have
 *                  accepted first)
 * @param volunteer who collects the goods (pickups only)
 * @param expiresAt when an unused shelter booking lapses (check-ins only)
 */
public record Handover(Kind kind,
                       @JsonProperty("request_id") String requestId,
                       @JsonProperty("resource_id") String resourceId,
                       RequestType type,
                       String itemName,
                       double quantity,
                       String unit,
                       RequestStatus status,
                       boolean ready,
                       Contact volunteer,
                       Instant matchedAt,
                       Instant expiresAt) {

    public enum Kind { PICKUP, CHECKIN }

    public record Contact(String name, String contact) {}
}
