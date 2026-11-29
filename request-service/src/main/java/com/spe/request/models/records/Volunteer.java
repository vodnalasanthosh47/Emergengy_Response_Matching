package com.spe.request.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.request.models.StoredValue;
import com.spe.request.models.enums.VolunteerStatus;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of a volunteer (SCHEMA.md §3) this service reads or changes: the capacity and the
 * active requests, plus name and contact for the organisations' handover list. Every other field
 * (location, ...) is kept as it is (StoredValue).
 */
@Getter
@Setter
public class Volunteer extends StoredValue {

    private String name;
    private String contact;

    private double currentCapacity;

    @JsonProperty("available_status")
    private VolunteerStatus availableStatus;

    @JsonProperty("active_request_ids")
    private List<String> activeRequestIds = new ArrayList<>();

    private int successfulRuns;

    /** Tasks this volunteer accepted that have ended (completed or cancelled), newest first. */
    @JsonProperty("past_request_ids")
    private List<String> pastRequestIds = new ArrayList<>();
}
