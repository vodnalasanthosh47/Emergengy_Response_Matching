package com.spe.matching.models;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A plain coordinate, e.g. a transport destination, with the place name the person chose (may be null). */
@JsonInclude(JsonInclude.Include.NON_NULL) // no place: the field is left out
public record Point(double lat, double lng, String place) {

    public Point(double lat, double lng) {
        this(lat, lng, null);
    }
}
