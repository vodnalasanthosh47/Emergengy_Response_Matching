package com.spe.resource.models.accounts;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.resource.models.enums.VolunteerStatus;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * Someone who delivers or drives (SCHEMA.md §3). Capacity, status and active requests are also
 * changed by the Matching and Request services; current_location by the Notification Service.
 */
@Getter
@Setter
public class Volunteer extends Account {

    @JsonProperty("volunteer_id")
    private String volunteerId;

    private double totalCapacity;   // kg it can carry
    private double currentCapacity; // kg left after active requests
    private int transportSeats;

    @JsonProperty("available_status")
    private VolunteerStatus availableStatus;

    @JsonProperty("active_request_ids")
    private List<String> activeRequestIds = new ArrayList<>();

    private int successfulRuns;

    @JsonProperty("current_location")
    private CurrentLocation currentLocation;

    @Override
    public String id() {
        return volunteerId;
    }
}
