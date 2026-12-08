package com.spe.matching.models.requests;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.matching.models.Location;
import com.spe.matching.models.Point;
import com.spe.matching.models.StoredValue;
import com.spe.matching.models.enums.FulfilmentMode;
import com.spe.matching.models.enums.RequestStatus;
import com.spe.matching.models.enums.RequestType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * The parts of an emergency request (SCHEMA.md §1) this service reads or fills in: the search
 * input (type, mode, quantity, location), the plan (allocations, volunteer, load, pickup OTP) and
 * the search progress (matchAttempts, matchingSince). Every other field is kept as it is.
 */
@Getter
@Setter
public class EmergencyRequest extends StoredValue {

    @JsonProperty("request_id")
    private String requestId;

    @JsonProperty("user_id")
    private String userId;

    private RequestType type;
    private String item; // MEDICINE only: stock must be this same catalogue entry
    private FulfilmentMode mode;
    private double quantityRequired;
    private Location location;
    private Point destination; // SERVICE only
    private RequestStatus status;
    private Instant matchedAt;

    private List<Allocation> allocations = new ArrayList<>();

    @JsonProperty("assigned_volunteer_id")
    private String assignedVolunteerId;

    private double volunteerLoad;

    @JsonProperty("rejected_volunteer_ids")
    private List<String> rejectedVolunteerIds = new ArrayList<>();

    private int matchAttempts;
    private Instant matchingSince;
    private Instant retryDueAt; // when the retry message in flight comes back: one at a time
    private Instant sweptAt;    // last time SupplyWatch re-queued it early

    @JsonProperty("pickup_otp")
    private String pickupOtp;
}
