package com.spe.resource.models.enums;

import java.util.Map;

/**
 * The type table (C7, SCHEMA.md "Request Types & Fulfilment Modes"): each type's fulfilment mode,
 * canonical unit, the input units it accepts (with their factor to the canonical unit), and for
 * deliveries the kilograms a volunteer carries per unit.
 */
public enum RequestType {
    WATER(FulfilmentMode.DELIVERY, "L", 1.0, false,
            Map.of("l", 1.0, "litre", 1.0, "liter", 1.0, "litres", 1.0, "liters", 1.0, "ml", 0.001)),
    FOOD(FulfilmentMode.DELIVERY, "kg", 1.0, false, Map.of("kg", 1.0, "g", 0.001)),
    MEDICINE(FulfilmentMode.DELIVERY, "units", 0.1, true, Map.of("unit", 1.0, "units", 1.0)),
    SHELTER(FulfilmentMode.DIRECT, "beds", 0, true, Map.of("bed", 1.0, "beds", 1.0)),
    TRANSPORT(FulfilmentMode.SERVICE, "seats", 0, true, Map.of("seat", 1.0, "seats", 1.0));

    private final FulfilmentMode mode;
    private final String unit;
    private final double loadPerUnit;
    private final boolean countable;
    private final Map<String, Double> unitFactors; // lower-case input unit → factor

    RequestType(FulfilmentMode mode, String unit, double loadPerUnit, boolean countable, Map<String, Double> unitFactors) {
        this.mode = mode;
        this.unit = unit;
        this.loadPerUnit = loadPerUnit;
        this.countable = countable;
        this.unitFactors = unitFactors;
    }

    public FulfilmentMode mode() {
        return mode;
    }

    /** The canonical unit every quantity of this type is stored in. */
    public String unit() {
        return unit;
    }

    /** Kilograms carried per canonical unit (deliveries only). */
    public double loadPerUnit() {
        return loadPerUnit;
    }

    /** Whole numbers only (units, beds, seats). */
    public boolean countable() {
        return countable;
    }

    /** Factor from an input unit to the canonical one, or null if the unit is not accepted. */
    public Double factorFor(String inputUnit) {
        return unitFactors.get(inputUnit);
    }

    /** Organisations can register stock of this type: WATER, FOOD, MEDICINE, SHELTER. */
    public boolean isResourceType() {
        return mode == FulfilmentMode.DELIVERY || mode == FulfilmentMode.DIRECT;
    }
}
