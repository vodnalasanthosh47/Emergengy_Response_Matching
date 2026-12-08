package com.spe.resource.models.resources;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

/** PUT /resources/{id}: deactivate/reactivate, and/or move a mobile resource (lat + lng together). */
public record UpdateResourceRequest(
        Boolean active,
        @DecimalMin("-90") @DecimalMax("90") Double lat,
        @DecimalMin("-180") @DecimalMax("180") Double lng,
        String place) {

    public boolean moves() {
        return lat != null || lng != null;
    }
}
