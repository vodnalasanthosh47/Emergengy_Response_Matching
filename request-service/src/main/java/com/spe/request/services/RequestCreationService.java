package com.spe.request.services;

import com.spe.request.exceptions.ApiException;
import com.spe.request.models.Location;
import com.spe.request.models.api.CreateRequestBody;
import com.spe.request.models.api.CreatedResponse;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.enums.RequestType;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import com.spe.request.services.domain.Geohash;
import com.spe.request.services.domain.Keys;
import com.spe.request.services.domain.Quantities;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;
import org.springframework.stereotype.Service;

/** Q1: a user asks for help. */
@Service
public class RequestCreationService {

    /** The new request, and whether the Matching Service has been told about it yet. */
    public record Created(CreatedResponse response, boolean published) {}

    private final StorageRepository storage;
    private final OtpService otps;
    private final EventService events;
    private final Clock clock;
    private final RequestMetrics metrics;
    private final MedicineCatalogue medicines;

    public RequestCreationService(StorageRepository storage, OtpService otps, EventService events, Clock clock,
                                  RequestMetrics metrics, MedicineCatalogue medicines) {
        this.storage = storage;
        this.otps = otps;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
        this.medicines = medicines;
    }

    /**
     * Saves the request as PENDING, then publishes request.created. The save is what counts: if the
     * broker is down the request is still accepted (published = false, answered with 202) and the
     * maintenance loop publishes it later.
     */
    public Created create(AuthUser user, CreateRequestBody body) {
        RequestType type = parseType(body.type());
        if (type.mode() == FulfilmentMode.SERVICE && body.destination() == null) {
            throw ApiException.badRequest("destination is required for TRANSPORT");
        }
        Quantities.Quantity qty = Quantities.normalise(type, body.quantityRequired(), body.measuringMetric());
        MedicineCatalogue.Medicine medicine = medicines.itemFor(type, body.item());
        boolean needsRide = Boolean.TRUE.equals(body.needsRide());
        if (needsRide && type.mode() != FulfilmentMode.DIRECT) {
            throw ApiException.badRequest("only shelter bookings can include a ride");
        }
        String id = Keys.newIdHashedKey(RequestStore.COLLECTION);
        Instant now = Times.now(clock);

        EmergencyRequest r = new EmergencyRequest();
        r.setRequestId(id);
        r.setUserId(user.id());
        r.setType(type);
        if (medicine != null) {
            r.setItem(medicine.id());
            r.setItemName(medicine.name());
        }
        r.setMode(type.mode());
        r.setQuantityRequired(qty.amount());
        r.setMeasuringMetric(qty.unit());
        r.setLocation(new Location(body.lat(), body.lng(), Geohash.encode(body.lat(), body.lng()), body.place()));
        r.setDestination(type.mode() == FulfilmentMode.SERVICE ? body.destination() : null);
        r.setNeedsRide(needsRide);
        r.setDetails(body.details() == null ? new ArrayList<>() : new ArrayList<>(body.details()));
        r.setStatus(RequestStatus.PENDING);
        r.setTimeOfRequest(now);
        r.setMatchingSince(now);
        r.setDeliveryOtp(otps.generate());

        storage.create(id, r);
        metrics.created(r);
        boolean published = events.publishRequestCreated(r);
        return new Created(new CreatedResponse(id, r.getDeliveryOtp()), published);
    }

    private static RequestType parseType(String raw) {
        try {
            return RequestType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("type must be WATER, FOOD, MEDICINE, SHELTER or TRANSPORT");
        }
    }
}
