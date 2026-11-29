package com.spe.resource.models.enums;

/** A volunteer's availability. UNAVAILABLE is the off-duty toggle; the others follow capacity. */
public enum VolunteerStatus {
    AVAILABLE, OCCUPIED, UNAVAILABLE;

    /** C7 deriveVolunteerStatus: off duty stays off duty; otherwise AVAILABLE while capacity is left. */
    public static VolunteerStatus derive(VolunteerStatus current, double currentCapacity) {
        if (current == UNAVAILABLE) {
            return UNAVAILABLE;
        }
        return currentCapacity > 0 ? AVAILABLE : OCCUPIED;
    }
}
