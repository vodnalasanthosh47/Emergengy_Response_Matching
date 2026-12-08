package com.spe.request.models.requests;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.request.models.Location;
import com.spe.request.models.Point;
import com.spe.request.models.StoredValue;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.enums.RequestType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.Getter;
import lombok.Setter;

/**
 * An emergency request (SCHEMA.md §1). The Matching Service fills in allocations, the volunteer,
 * the load and pickup_otp; this service moves it through the rest of its lifecycle.
 */
@Getter
@Setter
public class EmergencyRequest extends StoredValue {

    @JsonProperty("request_id")
    private String requestId;

    @JsonProperty("user_id")
    private String userId;

    private RequestType type;
    private String item;     // MEDICINE only: the catalogue id matching filters on
    private String itemName; // MEDICINE only: what people read, e.g. "Paracetamol 500 mg tablet"
    private FulfilmentMode mode;
    private double quantityRequired;
    private String measuringMetric;
    private Location location;
    private Point destination; // SERVICE only
    private List<Map<String, Object>> details = new ArrayList<>();
    private RequestStatus status;

    private Instant timeOfRequest;
    private Instant matchedAt;
    private Instant acceptedAt;
    private Instant inTransitAt;
    private Instant completedAt;
    private Instant cancelledAt;

    private List<Allocation> allocations = new ArrayList<>();

    @JsonProperty("assigned_volunteer_id")
    private String assignedVolunteerId;

    private double volunteerLoad;

    @JsonProperty("rejected_volunteer_ids")
    private List<String> rejectedVolunteerIds = new ArrayList<>();

    private int matchAttempts;
    private Instant matchingSince;
    private boolean releasePending; // reservations still to settle after CANCELLED / COMPLETED
    private Instant checkedOutAt;   // DIRECT only: the guest left the shelter and gave the beds back
    private boolean needsRide;      // DIRECT only: the guest asked for a ride to the shelter

    @JsonProperty("ride_request_id")
    private String rideRequestId;   // DIRECT: the ride made for this booking, once the bed is held

    @JsonProperty("booking_request_id")
    private String bookingRequestId; // SERVICE: the shelter booking this ride takes the guest to
    private boolean checkoutPending; // checked out, beds not yet back on the shelter
    private boolean overdue;

    @JsonProperty("pickup_otp")
    private String pickupOtp;

    @JsonProperty("delivery_otp")
    private String deliveryOtp;

    private int otpFailures;
    private Instant otpLockedUntil;

    public boolean anyPickedUp() {
        return allocations.stream().anyMatch(Allocation::pickedUp);
    }

    public boolean allPickedUp() {
        return !allocations.isEmpty() && allocations.stream().allMatch(Allocation::pickedUp);
    }

    public Optional<Allocation> allocationFor(String resourceId) {
        return allocations.stream().filter(a -> a.getResourceId().equals(resourceId)).findFirst();
    }

    public boolean assignedTo(String volunteerId) {
        return volunteerId != null && volunteerId.equals(assignedVolunteerId);
    }
}
