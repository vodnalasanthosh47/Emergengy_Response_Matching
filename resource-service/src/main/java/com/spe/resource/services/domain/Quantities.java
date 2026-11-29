package com.spe.resource.services.domain;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.models.enums.RequestType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Converts a quantity given in any accepted unit to the type's canonical unit (C7). */
public final class Quantities {

    /** A quantity in the canonical unit, e.g. (2.5, "L"). */
    public record Quantity(double amount, String unit) {}

    private Quantities() {}

    /**
     * normaliseQuantity: e.g. (WATER, 500, "mL") → (0.5, "L"). 400 if the unit is not accepted for
     * the type, the amount is not positive, or a countable type (units, beds, seats) is fractional.
     */
    public static Quantity normalise(RequestType type, double amount, String inputUnit) {
        Double factor = inputUnit == null ? null : type.factorFor(inputUnit.trim().toLowerCase(Locale.ROOT));
        if (factor == null) {
            throw ApiException.badRequest("unsupported unit for " + type + ": " + inputUnit);
        }
        if (!(amount > 0) || Double.isInfinite(amount)) {
            throw ApiException.badRequest("quantity must be positive");
        }
        // Round to 3 decimals so 0.1 + 0.2 style float noise never reaches storage.
        double canonical = BigDecimal.valueOf(amount * factor).setScale(3, RoundingMode.HALF_UP).doubleValue();
        if (type.countable() && canonical != Math.rint(canonical)) {
            throw ApiException.badRequest(type.unit() + " must be a whole number");
        }
        if (canonical <= 0) {
            throw ApiException.badRequest("quantity too small");
        }
        return new Quantity(canonical, type.unit());
    }
}
