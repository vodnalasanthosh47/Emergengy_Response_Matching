package com.spe.resource.models.accounts;

import java.time.Instant;

/** A volunteer's last reported position (written by the Notification Service). */
public record CurrentLocation(double lat, double lng, String geoCell, Instant reportedAt) {}
