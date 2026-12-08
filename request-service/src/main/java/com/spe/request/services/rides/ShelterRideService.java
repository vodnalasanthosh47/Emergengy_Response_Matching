package com.spe.request.services.rides;

import com.spe.request.exceptions.AlreadyExistsException;
import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.Location;
import com.spe.request.models.Point;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.enums.RequestType;
import com.spe.request.models.records.Resource;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Stored;
import com.spe.request.repository.StorageRepository;
import com.spe.request.config.AppProperties;
import com.spe.request.services.EventService;
import com.spe.request.services.OtpService;
import com.spe.request.services.RequestStore;
import com.spe.request.services.UserRequestService;
import com.spe.request.services.domain.Keys;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Rides to the shelter (Q17). A booking made with needsRide gets a linked TRANSPORT request once
 * its bed is held: from where the guest is to the shelter, one seat per bed. The ride is an
 * ordinary request from then on (matching, the passenger's pickup code, live tracking, the arrival
 * code); the booking is checked in by the shelter as usual.
 *
 * <p>Each pass is safe to repeat and to run in every replica: the ride's key is derived from the
 * booking's, so a second attempt finds it already there, and links are version-checked writes.
 * The same pass cancels rides whose booking has ended (a cancel that met a ride busy matching).
 */
@Service
public class ShelterRideService {

    private static final Logger log = LoggerFactory.getLogger(ShelterRideService.class);
    /** A ride in one of these may still need cancelling when its booking ends. */
    private static final Set<RequestStatus> RIDE_OPEN = Set.of(
            RequestStatus.PENDING, RequestStatus.MATCHING, RequestStatus.REQUEUING, RequestStatus.MATCHED,
            RequestStatus.ACCEPTED, RequestStatus.UNFULFILLED);
    /** The guest is still getting there: the booking must not lapse meanwhile. */
    private static final Set<RequestStatus> RIDE_UNDER_WAY = Set.of(
            RequestStatus.PENDING, RequestStatus.MATCHING, RequestStatus.REQUEUING, RequestStatus.MATCHED,
            RequestStatus.ACCEPTED, RequestStatus.IN_TRANSIT);

    private final StorageRepository storage;
    private final RequestStore requests;
    private final OtpService otps;
    private final EventService events;
    private final UserRequestService userRequests;
    private final Clock clock;
    private final int queryLimit;

    public ShelterRideService(StorageRepository storage, RequestStore requests, OtpService otps, EventService events,
                              UserRequestService userRequests, Clock clock, AppProperties props) {
        this.storage = storage;
        this.requests = requests;
        this.otps = otps;
        this.events = events;
        this.userRequests = userRequests;
        this.clock = clock;
        this.queryLimit = props.storage().queryLimit();
    }

    /** One pass: rides for newly held beds, and no rides left for ended bookings. */
    public void runOnce() {
        for (EmergencyRequest booking : find(RequestType.SHELTER, Set.of(RequestStatus.MATCHED))) {
            if (booking.isNeedsRide() && booking.getRideRequestId() == null) {
                try {
                    linkRide(booking.getRequestId());
                } catch (RuntimeException e) {
                    log.warn("ride for booking {} not created yet: {}", booking.getRequestId(), e.getMessage());
                }
            }
        }
        for (EmergencyRequest ride : find(RequestType.TRANSPORT, RIDE_OPEN)) {
            if (ride.getBookingRequestId() != null && bookingEnded(ride.getBookingRequestId())) {
                userRequests.cancelLinked(ride.getRequestId());
            }
        }
    }

    /** Creates the booking's ride (once) and links the two. */
    public void linkRide(String bookingId) {
        EmergencyRequest booking = requests.get(bookingId);
        if (booking.getStatus() != RequestStatus.MATCHED || !booking.isNeedsRide() || booking.getRideRequestId() != null) {
            return;
        }
        Resource shelter = storage.get(booking.getAllocations().getFirst().getResourceId(), Resource.class).value();
        Location at = shelter.getLocation();
        String rideId = Keys.derivedIdHashedKey(RequestStore.COLLECTION, "ride-for:" + bookingId);
        EmergencyRequest ride = ride(rideId, booking, new Point(at.lat(), at.lng(), at.place()));
        boolean created;
        try {
            storage.create(rideId, ride);
            created = true;
        } catch (AlreadyExistsException e) {
            created = false; // made by an earlier, interrupted pass
        }
        requests.update(bookingId, b -> {
            if (b.getRideRequestId() != null) {
                return Optional.empty();
            }
            b.setRideRequestId(rideId);
            return Optional.of(b);
        });
        if (created) {
            events.publishRequestCreated(ride); // if this fails, the maintenance loop publishes it later
            log.info("ride {} requested for shelter booking {}", rideId, bookingId);
        }
    }

    /**
     * When a held bed's check-in clock starts: when the bed was held, or, if a ride was asked for,
     * when that ride ended. Empty while the guest is still on the way (the booking must not lapse).
     */
    public Optional<Instant> checkinClockStart(EmergencyRequest booking) {
        if (booking.getRideRequestId() == null) {
            return booking.isNeedsRide() ? Optional.empty() : Optional.ofNullable(booking.getMatchedAt());
        }
        try {
            Stored<EmergencyRequest> ride = requests.getDoc(booking.getRideRequestId());
            if (RIDE_UNDER_WAY.contains(ride.value().getStatus())) {
                return Optional.empty();
            }
            Instant ended = ride.updatedAt();
            Instant matched = booking.getMatchedAt();
            return Optional.of(matched == null || ended.isAfter(matched) ? ended : matched);
        } catch (NotFoundException e) {
            return Optional.ofNullable(booking.getMatchedAt());
        }
    }

    private EmergencyRequest ride(String id, EmergencyRequest booking, Point shelter) {
        Instant now = Times.now(clock);
        EmergencyRequest r = new EmergencyRequest();
        r.setRequestId(id);
        r.setUserId(booking.getUserId());
        r.setType(RequestType.TRANSPORT);
        r.setMode(FulfilmentMode.SERVICE);
        r.setQuantityRequired(booking.getQuantityRequired()); // one seat per bed
        r.setMeasuringMetric(RequestType.TRANSPORT.unit());
        r.setLocation(booking.getLocation());
        r.setDestination(shelter);
        r.setDetails(new ArrayList<>(List.of(Map.of("note", "Ride to a shelter booking"))));
        r.setBookingRequestId(booking.getRequestId());
        r.setStatus(RequestStatus.PENDING);
        r.setTimeOfRequest(now);
        r.setMatchingSince(now);
        r.setDeliveryOtp(otps.generate());
        return r;
    }

    private boolean bookingEnded(String bookingId) {
        try {
            RequestStatus s = requests.get(bookingId).getStatus();
            return s == RequestStatus.CANCELLED || s == RequestStatus.UNFULFILLED;
        } catch (NotFoundException e) {
            return true;
        }
    }

    private List<EmergencyRequest> find(RequestType type, Set<RequestStatus> statuses) {
        return storage.query(Map.of(
                "indexes.collection", RequestStore.COLLECTION,
                "indexes.type", type.name(),
                "indexes.status", Map.of("$in", statuses.stream().map(Enum::name).toList())),
                queryLimit, EmergencyRequest.class).docs().stream().map(Stored::value).toList();
    }
}
