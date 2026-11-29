package com.spe.resource.services.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.models.enums.RequestType;
import com.spe.resource.services.domain.Quantities.Quantity;
import org.junit.jupiter.api.Test;

class QuantitiesTest {

    @Test
    void convertsToCanonicalUnit() {
        assertThat(Quantities.normalise(RequestType.WATER, 500, "mL")).isEqualTo(new Quantity(0.5, "L"));
        assertThat(Quantities.normalise(RequestType.WATER, 20, "litres")).isEqualTo(new Quantity(20, "L"));
        assertThat(Quantities.normalise(RequestType.FOOD, 1500, "g")).isEqualTo(new Quantity(1.5, "kg"));
        assertThat(Quantities.normalise(RequestType.MEDICINE, 30, "units")).isEqualTo(new Quantity(30, "units"));
        assertThat(Quantities.normalise(RequestType.SHELTER, 12, "Beds")).isEqualTo(new Quantity(12, "beds"));
    }

    @Test
    void roundsFloatNoise() {
        assertThat(Quantities.normalise(RequestType.WATER, 333, "ml").amount()).isEqualTo(0.333);
        assertThat(Quantities.normalise(RequestType.FOOD, 0.1 + 0.2, "kg").amount()).isEqualTo(0.3);
    }

    @Test
    void rejectsBadInput() {
        bad(() -> Quantities.normalise(RequestType.WATER, 5, "kg"), "unsupported unit for WATER: kg");
        bad(() -> Quantities.normalise(RequestType.WATER, 5, null), "unsupported unit for WATER: null");
        bad(() -> Quantities.normalise(RequestType.FOOD, 0, "kg"), "quantity must be positive");
        bad(() -> Quantities.normalise(RequestType.FOOD, -2, "kg"), "quantity must be positive");
        bad(() -> Quantities.normalise(RequestType.FOOD, Double.NaN, "kg"), "quantity must be positive");
        bad(() -> Quantities.normalise(RequestType.SHELTER, 2.5, "beds"), "beds must be a whole number");
        bad(() -> Quantities.normalise(RequestType.WATER, 0.1, "ml"), "quantity too small");
    }

    static void bad(Runnable r, String message) {
        assertThatThrownBy(r::run).isInstanceOf(ApiException.class).hasMessage(message);
    }
}
