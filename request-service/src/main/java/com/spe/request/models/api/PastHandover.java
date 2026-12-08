package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.enums.RequestType;
import java.time.Instant;

/**
 * A handover that happened: stock given to a volunteer (PICKUP) or beds taken at check-in.
 *
 * @param at     when it was handed over
 * @param status where the request stands now (e.g. COMPLETED, or IN_TRANSIT while delivering)
 */
public record PastHandover(Handover.Kind kind,
                           @JsonProperty("request_id") String requestId,
                           @JsonProperty("resource_id") String resourceId,
                           RequestType type,
                           String itemName,
                           double quantity,
                           String unit,
                           RequestStatus status,
                           Handover.Contact volunteer,
                           Instant at) {}
