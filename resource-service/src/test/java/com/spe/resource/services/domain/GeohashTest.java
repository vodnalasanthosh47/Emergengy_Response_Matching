package com.spe.resource.services.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
}
