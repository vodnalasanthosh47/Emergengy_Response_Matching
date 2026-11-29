package com.spe.notification.services.domain;

/**
 * Geohash encoding (C1). A geohash names a rectangle on the map; each extra character splits it
 * into 32 smaller ones. At precision 5 a cell is about 4.9 km × 4.9 km, which is what geoCell and
 * homeCell use.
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
}
