package com.spe.matching.services.domain;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Geohash encoding (C1). A geohash names a rectangle on the map; each extra character splits it
 * into 32 smaller ones. At precision 5 a cell is about 4.9 km × 4.9 km, which is what geoCell and
 * homeCell use. Matching searches a square "ring" of cells around a point.
 */
public final class Geohash {

    public static final int PRECISION = 5;

    private static final String BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";

    private Geohash() {}

    /** The precision-5 cell containing (lat, lng). */
    public static String encode(double lat, double lng) {
        return encode(lat, lng, PRECISION);
    }

    /**
     * Halves the longitude and latitude ranges in turn, recording which half the point is in
     * (one bit each); every 5 bits become one base-32 character.
     */
    public static String encode(double lat, double lng, int precision) {
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180 || Double.isNaN(lat) || Double.isNaN(lng)) {
            throw new IllegalArgumentException("coordinates out of range: " + lat + ", " + lng);
        }
        double[] latRange = {-90, 90};
        double[] lngRange = {-180, 180};
        StringBuilder out = new StringBuilder(precision);
        boolean lngTurn = true; // geohash starts with longitude
        int bits = 0;
        int ch = 0;
        while (out.length() < precision) {
            double[] range = lngTurn ? lngRange : latRange;
            double value = lngTurn ? lng : lat;
            double mid = (range[0] + range[1]) / 2;
            ch <<= 1;
            if (value >= mid) {
                ch |= 1;
                range[0] = mid;
            } else {
                range[1] = mid;
            }
            lngTurn = !lngTurn;
            if (++bits == 5) {
                out.append(BASE32.charAt(ch));
                bits = 0;
                ch = 0;
            }
        }
        return out.toString();
    }

    /**
     * C1 geo.ring: the cell and every cell within k steps of it, a (2k+1) × (2k+1) square
     * (k=1 → 9 cells ≈ 15 km across, k=2 → 25 cells, k=3 → 49 cells). Neighbours are found by
     * stepping one cell width or height from the cell's centre; longitude wraps around the date
     * line, and rows past a pole are left out.
     */
    public static Set<String> ring(String cell, int k) {
        double[][] box = bounds(cell);
        double height = box[0][1] - box[0][0];
        double width = box[1][1] - box[1][0];
        double lat = (box[0][0] + box[0][1]) / 2;
        double lng = (box[1][0] + box[1][1]) / 2;

        Set<String> cells = new LinkedHashSet<>();
        for (int dy = -k; dy <= k; dy++) {
            double y = lat + dy * height;
            if (y < -90 || y > 90) {
                continue;
            }
            for (int dx = -k; dx <= k; dx++) {
                cells.add(encode(y, wrap(lng + dx * width), cell.length()));
            }
        }
        return cells;
    }

    /** The cell's {latMin, latMax} and {lngMin, lngMax}: encode run backwards. */
    static double[][] bounds(String cell) {
        double[] latRange = {-90, 90};
        double[] lngRange = {-180, 180};
        boolean lngTurn = true;
        for (char c : cell.toCharArray()) {
            int ch = BASE32.indexOf(c);
            if (ch < 0) {
                throw new IllegalArgumentException("not a geohash: " + cell);
            }
            for (int bit = 4; bit >= 0; bit--) {
                double[] range = lngTurn ? lngRange : latRange;
                double mid = (range[0] + range[1]) / 2;
                if ((ch >> bit & 1) == 1) {
                    range[0] = mid;
                } else {
                    range[1] = mid;
                }
                lngTurn = !lngTurn;
            }
        }
        return new double[][] {latRange, lngRange};
    }

    private static double wrap(double lng) {
        return lng >= 180 ? lng - 360 : lng < -180 ? lng + 360 : lng;
    }
}
