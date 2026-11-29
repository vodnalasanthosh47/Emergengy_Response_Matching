package com.spe.matching.models.requests;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** How much of one resource is reserved for a request. pickedUpAt: when it was handed over. */
@Getter
@Setter
public class Allocation {

    @JsonProperty("resource_id")
    private String resourceId;

    private double quantity;
    private Instant pickedUpAt;

    public boolean pickedUp() {
        return pickedUpAt != null;
    }
}
