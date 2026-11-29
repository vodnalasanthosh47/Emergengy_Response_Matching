package com.spe.matching.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.matching.models.Location;
import com.spe.matching.models.ReportedLocation;
import com.spe.matching.models.StoredValue;
import com.spe.matching.models.enums.VolunteerStatus;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of a volunteer (SCHEMA.md §3) matching reads (position, capacity, seats, contact for
 * the notifications) and changes (capacity, active requests). Every other field is kept as it is.
 */
@Getter
@Setter
public class Volunteer extends StoredValue {

    private String name;
    private String contact;
    private Location location; // registered base

    @JsonProperty("current_location")
    private ReportedLocation currentLocation; // last GPS report, if any

    private double totalCapacity;
    private double currentCapacity;
    private int transportSeats;

    @JsonProperty("available_status")
    private VolunteerStatus availableStatus;

    @JsonProperty("active_request_ids")
    private List<String> activeRequestIds = new ArrayList<>();

    /** Where the volunteer is: the last report if there is one, otherwise the base. */
    public Location position() {
        return currentLocation != null ? currentLocation.toLocation() : location;
    }
}
