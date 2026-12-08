package com.spe.matching.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.matching.models.Location;
import com.spe.matching.models.StoredValue;
import com.spe.matching.models.enums.RequestType;
import com.spe.matching.models.enums.ResourceStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of a resource (SCHEMA.md §2) matching reads (where it is, whether it moves, how much
 * is left) and changes (reservations). Every other field is kept as it is (StoredValue).
 */
@Getter
@Setter
public class Resource extends StoredValue {

    @JsonProperty("provider_org_id")
    private String providerOrgId;

    @JsonProperty("is_mobile")
    private boolean mobile;

    private RequestType type;
    private String item; // MEDICINE only
    private Location location;
    private double quantityAvailable;
    private Map<String, Double> reservations = new LinkedHashMap<>(); // request_id → quantity
    private ResourceStatus status;
}
