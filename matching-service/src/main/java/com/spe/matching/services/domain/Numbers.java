package com.spe.matching.services.domain;

/** Quantities are kept to 3 decimals, so repeated adds and subtracts never drift. */
public final class Numbers {

    private Numbers() {}

    public static double round3(double x) {
        return Math.round(x * 1000) / 1000.0;
    }
}
