package com.spe.matching.models;

import java.time.Instant;

/** A volunteer's last reported position (saved by the Notification Service) and when it came. */
public record ReportedLocation(double lat, double lng, String geoCell, Instant reportedAt) {

    public Location toLocation() {
        return new Location(lat, lng, geoCell);
    }
}
