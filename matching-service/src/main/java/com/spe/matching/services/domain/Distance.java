package com.spe.matching.services.domain;

import com.spe.matching.models.Location;

/** Straight-line distance on the Earth's surface (C1 geo.distanceKm). */
public final class Distance {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private Distance() {}

    /** Haversine formula: accurate to well under 1% at the distances matching deals with. */
    public static double km(Location a, Location b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
