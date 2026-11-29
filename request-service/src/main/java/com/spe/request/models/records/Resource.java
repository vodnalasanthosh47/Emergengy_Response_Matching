package com.spe.request.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.request.models.StoredValue;
import com.spe.request.models.enums.ResourceStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of a resource (SCHEMA.md §2) this service reads or changes when it settles
 * reservations. Every other field is kept as it is (StoredValue).
 */
@Getter
@Setter
public class Resource extends StoredValue {

    @JsonProperty("provider_org_id")
    private String providerOrgId;

    private double quantityAvailable;
    private Map<String, Double> reservations = new LinkedHashMap<>(); // request_id → quantity

    /** Past handovers, oldest first, at most ReservationService.MAX_HANDOVER_LOG. */
    @JsonProperty("handover_log")
    private List<HandoverLogEntry> handoverLog = new ArrayList<>();
    private ResourceStatus status;
}
