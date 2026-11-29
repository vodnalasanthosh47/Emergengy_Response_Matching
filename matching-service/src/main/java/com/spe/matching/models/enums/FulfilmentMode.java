package com.spe.matching.models.enums;

/** How a request of some type is fulfilled. */
public enum FulfilmentMode {
    /** A volunteer collects goods from resources and brings them to the user. */
    DELIVERY,
    /** Beds are reserved at one shelter; the user goes there. */
    DIRECT,
    /** A volunteer with a vehicle drives the user. */
    SERVICE
}
