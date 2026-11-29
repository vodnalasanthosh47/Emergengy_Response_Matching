package com.spe.resource.models.accounts;

/** A point and its geohash cell (precision 5). */
public record Location(double lat, double lng, String geoCell) {}
