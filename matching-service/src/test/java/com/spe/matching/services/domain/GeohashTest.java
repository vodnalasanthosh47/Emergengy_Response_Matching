package com.spe.matching.services.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;

class GeohashTest {

    /** Published reference values. */
    @Test
    void knownCells() {
        assertThat(Geohash.encode(42.6, -5.6)).isEqualTo("ezs42");
        assertThat(Geohash.encode(57.64911, 10.40744)).isEqualTo("u4pru");
        assertThat(Geohash.encode(57.64911, 10.40744, 11)).isEqualTo("u4pruydqqvj");
    }

    @Test
    void corners() {
        assertThat(Geohash.encode(-90, -180)).isEqualTo("00000");
        assertThat(Geohash.encode(90, 180)).isEqualTo("zzzzz");
    }

    /** Points a few hundred metres apart usually share a cell; far apart ones never do. */
    @Test
    void nearbyPointsShareACell() {
        assertThat(Geohash.encode(12.9716, 77.5946)).isEqualTo(Geohash.encode(12.9720, 77.5950));
        assertThat(Geohash.encode(12.9716, 77.5946)).isNotEqualTo(Geohash.encode(13.0827, 80.2707));
    }

    @Test
    void rejectsBadCoordinates() {
        assertThatThrownBy(() -> Geohash.encode(91, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Geohash.encode(0, -181)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Geohash.encode(Double.NaN, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ringsAreSquaresOfCells() {
        Set<String> one = Geohash.ring("tdr1w", 1);
        assertThat(one).hasSize(9).contains("tdr1w");
        assertThat(Geohash.ring("tdr1w", 2)).hasSize(25).containsAll(one);
        assertThat(Geohash.ring("tdr1w", 3)).hasSize(49);
        assertThat(Geohash.ring("tdr1w", 0)).containsExactly("tdr1w");
    }

    /** The 8 neighbours are the cells of points one cell-width away in each direction. */
    @Test
    void ringOneHoldsTheNeighbours() {
        double lat = 12.9716;
        double lng = 77.5946;
        Set<String> ring = Geohash.ring(Geohash.encode(lat, lng), 1);
        for (double dLat : new double[] {-0.04, 0, 0.04}) {
            for (double dLng : new double[] {-0.04, 0, 0.04}) {
                assertThat(ring).contains(Geohash.encode(lat + dLat, lng + dLng));
            }
        }
    }

    @Test
    void ringsWrapAroundTheDateLine() {
        String east = Geohash.encode(0, 179.99);
        assertThat(Geohash.ring(east, 1)).hasSize(9).contains(Geohash.encode(0, -179.99));
    }

    @Test
    void ringsStopAtThePole() {
        assertThat(Geohash.ring(Geohash.encode(89.99, 0), 1)).hasSize(6);
    }
}
