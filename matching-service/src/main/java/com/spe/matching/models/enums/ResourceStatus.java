package com.spe.matching.models.enums;

/** A resource's status. INACTIVE is set by its organisation; the others follow the stock. */
public enum ResourceStatus {
    AVAILABLE, DEPLETED, INACTIVE;

    /** C7 deriveResourceStatus: INACTIVE stays INACTIVE; otherwise AVAILABLE while stock is left. */
    public static ResourceStatus derive(ResourceStatus current, double quantityAvailable) {
        if (current == INACTIVE) {
            return INACTIVE;
        }
        return quantityAvailable > 0 ? AVAILABLE : DEPLETED;
    }
}
