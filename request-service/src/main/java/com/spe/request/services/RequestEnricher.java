package com.spe.request.services;

import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.records.Resource;
import com.spe.request.models.records.Volunteer;
import com.spe.request.models.requests.Allocation;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.repository.StorageRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Adds what a request view needs beyond the request record itself (Q10), so the apps never have
 * to read other records: who is coming (the volunteer's name and contact), and for the assigned
 * volunteer where to collect from (each pickup's location and organisation). A record that has
 * gone is left out rather than failing the view.
 */
@Component
public class RequestEnricher {

    private final StorageRepository storage;

    public RequestEnricher(StorageRepository storage) {
        this.storage = storage;
    }

    /** {name, contact} of the assigned volunteer, or null. */
    public Map<String, Object> volunteer(EmergencyRequest r) {
        if (r.getAssignedVolunteerId() == null) {
            return null;
        }
        try {
            Volunteer v = storage.get(r.getAssignedVolunteerId(), Volunteer.class).value();
            return contact(v.getName(), v.getContact());
        } catch (NotFoundException e) {
            return null;
        }
    }

    /** A shelter booking's shelter: {resource_id, location}, or null if the shelter is gone. */
    public Map<String, Object> shelter(EmergencyRequest r) {
        String id = r.getAllocations().getFirst().getResourceId();
        try {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("resource_id", id);
            s.put("location", storage.get(id, Resource.class).value().getLocation());
            return s;
        } catch (NotFoundException e) {
            return null;
        }
    }

    /** One entry per allocation: {resource_id, quantity, pickedUpAt, location, organisation {name, contact}}. */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> pickups(EmergencyRequest r) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Allocation a : r.getAllocations()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("resource_id", a.getResourceId());
            p.put("quantity", a.getQuantity());
            p.put("pickedUpAt", a.getPickedUpAt());
            try {
                Resource res = storage.get(a.getResourceId(), Resource.class).value();
                p.put("location", res.getLocation());
                Map<String, Object> org = storage.get(res.getProviderOrgId(), Map.class).value();
                p.put("organisation", contact((String) org.get("name"), (String) org.get("contact")));
            } catch (NotFoundException e) {
                // resource or organisation gone: the pickup is still listed, without details
            }
            out.add(p);
        }
        return out;
    }

    private static Map<String, Object> contact(String name, String contact) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("contact", contact);
        return m;
    }
}
