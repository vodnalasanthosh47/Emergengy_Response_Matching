package com.spe.matching.services;

import com.spe.matching.models.Location;
import com.spe.matching.models.records.Resource;
import com.spe.matching.models.records.Volunteer;
import com.spe.matching.models.requests.Allocation;
import com.spe.matching.models.requests.EmergencyRequest;
import com.spe.matching.repository.StorageRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Tells everyone involved about a new match (M9), with what each needs to act:
 * <ul>
 *   <li>DELIVERY: the volunteer gets the pickups, drop-off and pickup OTP (TASK_ASSIGNED); each
 *       organisation its own pickups and who is coming, never the OTP (PICKUP_SCHEDULED); the user
 *       who is coming (MATCHED).</li>
 *   <li>SERVICE: the volunteer gets where to collect the user and where to go; the user who is coming.</li>
 *   <li>DIRECT: the shelter's organisation gets the booking (BOOKING_HELD); the user where to go.</li>
 * </ul>
 */
@Service
public class MatchNotifier {

    private final StorageRepository storage;
    private final EventService events;

    public MatchNotifier(StorageRepository storage, EventService events) {
        this.storage = storage;
        this.events = events;
    }

    public void matched(EmergencyRequest req) {
        Map<String, Resource> resources = new LinkedHashMap<>();
        for (Allocation a : req.getAllocations()) {
            resources.put(a.getResourceId(), storage.get(a.getResourceId(), Resource.class).value());
        }
        switch (req.getType().mode()) {
            case DELIVERY -> delivery(req, resources);
            case SERVICE -> transport(req);
            case DIRECT -> shelter(req, resources.get(req.getAllocations().getFirst().getResourceId()));
        }
    }

    private void delivery(EmergencyRequest req, Map<String, Resource> resources) {
        Volunteer vol = volunteer(req);
        List<Map<String, Object>> pickups = new ArrayList<>();
        Map<String, List<Map<String, Object>>> byOrg = new LinkedHashMap<>();
        for (Allocation a : req.getAllocations()) {
            Resource r = resources.get(a.getResourceId());
            pickups.add(payload("resource_id", a.getResourceId(), "location", r.getLocation(), "quantity", a.getQuantity()));
            byOrg.computeIfAbsent(r.getProviderOrgId(), k -> new ArrayList<>())
                    .add(payload("resource_id", a.getResourceId(), "quantity", a.getQuantity()));
        }

        events.notify(EventService.VOLUNTEER, req.getAssignedVolunteerId(), "TASK_ASSIGNED", payload(
                "request_id", req.getRequestId(), "mode", req.getType().mode(), "dropoff", req.getLocation(),
                "load", req.getVolunteerLoad(), "pickup_otp", req.getPickupOtp(), "pickups", pickups));
        byOrg.forEach((org, allocations) -> events.notify(EventService.ORGANISATION, org, "PICKUP_SCHEDULED", payload(
                "request_id", req.getRequestId(), "allocations", allocations, "volunteer", contactOf(vol))));
        events.notify(EventService.USER, req.getUserId(), "MATCHED", payload(
                "request_id", req.getRequestId(), "volunteer", contactOf(vol)));
    }

    private void transport(EmergencyRequest req) {
        Volunteer vol = volunteer(req);
        events.notify(EventService.VOLUNTEER, req.getAssignedVolunteerId(), "TASK_ASSIGNED", payload(
                "request_id", req.getRequestId(), "mode", req.getType().mode(), "pickup", req.getLocation(),
                "destination", req.getDestination(), "seats", req.getQuantityRequired()));
        events.notify(EventService.USER, req.getUserId(), "MATCHED", payload(
                "request_id", req.getRequestId(), "volunteer", contactOf(vol)));
    }

    private void shelter(EmergencyRequest req, Resource shelter) {
        Location where = shelter.getLocation();
        events.notify(EventService.ORGANISATION, shelter.getProviderOrgId(), "BOOKING_HELD", payload(
                "request_id", req.getRequestId(), "beds", req.getQuantityRequired()));
        events.notify(EventService.USER, req.getUserId(), "MATCHED", payload(
                "request_id", req.getRequestId(), "shelter", payload("location", where)));
    }

    private Volunteer volunteer(EmergencyRequest req) {
        return storage.get(req.getAssignedVolunteerId(), Volunteer.class).value();
    }

    private static Map<String, Object> contactOf(Volunteer v) {
        return payload("name", v.getName(), "contact", v.getContact());
    }

    /** A JSON object from key/value pairs, in order; null values are allowed (unlike Map.of). */
    private static Map<String, Object> payload(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }
}
