package com.spe.request.models;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** A plain coordinate, e.g. a transport destination, with the place name the person chose (may be null). */
@JsonInclude(JsonInclude.Include.NON_NULL) // no place: the field is left out
public record Point(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                    @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
                    String place) {

    public Point {
        place = Places.clean(place);
    }

    public Point(Double lat, Double lng) {
        this(lat, lng, null);
    }
}
