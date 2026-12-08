package com.spe.resource.models.accounts;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A point, its geohash cell (precision 5), and the place name the person chose for it (e.g.
 * "Malleshwaram, Bengaluru"), so screens can show a name without looking one up. place may be null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL) // no place: the field is left out
public record Location(double lat, double lng, String geoCell, String place) {

    public Location {
        place = Places.clean(place);
    }

    public Location(double lat, double lng, String geoCell) {
        this(lat, lng, geoCell, null);
    }
}
