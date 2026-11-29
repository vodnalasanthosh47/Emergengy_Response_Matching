package com.spe.notification.models;

import java.time.Instant;

/** A volunteer's last saved position (N7), read by matching to find who is nearby. */
public record ReportedLocation(double lat, double lng, String geoCell, Instant reportedAt) {}
