package com.spe.matching.models;

/** A point and its geohash cell (precision 5). */
public record Location(double lat, double lng, String geoCell) {}
