package com.spe.notification.models.records;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.notification.models.ReportedLocation;
import com.spe.notification.models.StoredValue;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of a volunteer (SCHEMA.md §3) this service reads (which requests are theirs, for GPS
 * frames) and writes (the position snapshot). Every other field is kept as it is (StoredValue).
 */
@Getter
@Setter
public class Volunteer extends StoredValue {

    @JsonProperty("current_location")
    private ReportedLocation currentLocation;

    @JsonProperty("active_request_ids")
    private List<String> activeRequestIds = new ArrayList<>();
}
