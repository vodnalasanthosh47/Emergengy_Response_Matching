package com.spe.matching.models.enums;

/**
 * The request lifecycle (SCHEMA.md "Request lifecycle"):
 *
 * <pre>
 * DELIVERY, SERVICE: PENDING → MATCHING → MATCHED → ACCEPTED → IN_TRANSIT → COMPLETED
 * DIRECT:            PENDING → MATCHING → MATCHED → COMPLETED
 * unassign:          MATCHED | ACCEPTED → REQUEUING → PENDING
 * give up / retry:   PENDING → UNFULFILLED → PENDING
 * cancel:            PENDING | MATCHED | ACCEPTED (no pickups) | UNFULFILLED → CANCELLED
 * </pre>
 */
public enum RequestStatus {
    PENDING, MATCHING, MATCHED, REQUEUING, ACCEPTED, IN_TRANSIT, COMPLETED, UNFULFILLED, CANCELLED
}
