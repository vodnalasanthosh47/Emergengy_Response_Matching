package com.spe.resource.models.resources;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.resource.models.StoredValue;
import com.spe.resource.models.accounts.Location;
import com.spe.resource.models.enums.RequestType;
import com.spe.resource.models.enums.ResourceStatus;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * Stock an organisation offers (SCHEMA.md §2). reservations and quantityAvailable are changed by
 * the Matching and Request services as stock is reserved, released and handed over.
 */
@Getter
@Setter
public class Resource extends StoredValue {

    @JsonProperty("resource_id")
    private String resourceId;

    @JsonProperty("provider_org_id")
    private String providerOrgId;

    private RequestType type;

    @JsonProperty("is_mobile")
    private boolean mobile;

    private Location location;
    private double totalQuantity;
    private double quantityAvailable;
    private Map<String, Double> reservations = new LinkedHashMap<>(); // request_id → quantity
    private String measuringMetric;
    private ResourceStatus status;
    private Instant createdAt;
}
