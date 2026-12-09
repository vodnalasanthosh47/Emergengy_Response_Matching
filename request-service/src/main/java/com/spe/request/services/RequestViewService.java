package com.spe.request.services;

import com.spe.request.config.AppProperties;
import com.spe.request.exceptions.ApiException;
import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.api.RequestList;
import com.spe.request.models.records.Resource;
import com.spe.request.models.records.Volunteer;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.requests.Allocation;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.QueryResult;
import com.spe.request.models.storage.Stored;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Role-filtered request views (Q10). OTPs are never in a generic view: the user sees the
 * delivery_otp (to show at drop-off), the assigned volunteer the pickup_otp (to show at pickup),
 * an organisation involved in the request neither. Anyone else gets 403. Views also name the
 * volunteer, but the requester's only once the volunteer has accepted: until then it is an offer
 * they may still turn down. The volunteer's view adds where to collect from (RequestEnricher).
 */
@Service
public class RequestViewService {

    private static final List<String> SECRET_FIELDS = List.of("pickup_otp", "delivery_otp", "otpFailures", "otpLockedUntil");

    private final RequestStore requests;
    private final StorageRepository storage;
    private final RequestEnricher enricher;
    private final JsonMapper json;
    private final int queryLimit;

    public RequestViewService(RequestStore requests, StorageRepository storage, RequestEnricher enricher,
                              JsonMapper json, AppProperties props) {
        this.requests = requests;
        this.storage = storage;
        this.enricher = enricher;
        this.json = json;
        this.queryLimit = props.storage().queryLimit();
    }

    /** GET /requests/{id} */
    public Map<String, Object> view(AuthUser caller, String id) {
        return viewOf(requests.getDoc(id), caller);
    }

    /** GET /tasks: the volunteer's active requests (one single-shard read each). */
    public List<Map<String, Object>> tasks(AuthUser volunteer) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : storage.get(volunteer.id(), Volunteer.class).value().getActiveRequestIds()) {
            try {
                out.add(viewOf(requests.getDoc(id), volunteer));
            } catch (ApiException e) {
                if (e.getStatus().value() != 404 && e.getStatus().value() != 403) {
                    throw e; // e.g. 503: say so rather than show a short list
                }
                // gone, or reassigned since the list was read: not a task any more
            }
        }
        return out;
    }

    /** GET /tasks/history: tasks the volunteer accepted that have ended, newest first. */
    public List<Map<String, Object>> pastTasks(AuthUser volunteer) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : storage.get(volunteer.id(), Volunteer.class).value().getPastRequestIds()) {
            try {
                out.add(viewOf(requests.getDoc(id), volunteer));
            } catch (ApiException e) {
                if (e.getStatus().value() != 404 && e.getStatus().value() != 403) {
                    throw e;
                }
            }
        }
        return out;
    }

    /** GET /requests: the user's own requests, from every shard (filtered on the user_id index). */
    public RequestList mine(AuthUser user) {
        QueryResult<EmergencyRequest> res = storage.query(Map.of(
                "indexes.collection", RequestStore.COLLECTION, "indexes.user_id", user.id()), queryLimit, EmergencyRequest.class);
        return new RequestList(res.docs().stream().map(d -> viewOf(d, user)).toList(), res.partial(), res.truncated());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> viewOf(Stored<EmergencyRequest> doc, AuthUser caller) {
        EmergencyRequest r = doc.value();
        Map<String, Object> view = json.convertValue(r, Map.class);
        SECRET_FIELDS.forEach(view::remove);
        view.put("updatedAt", doc.updatedAt());

        boolean ride = r.getMode() == FulfilmentMode.SERVICE;
        if (caller.id().equals(r.getUserId())) {
            view.put("delivery_otp", r.getDeliveryOtp());
            if (ride) {
                view.put("pickup_otp", r.getPickupOtp()); // a passenger gives it to the driver at pickup
            }
            if (r.getMode() == FulfilmentMode.DIRECT && !r.getAllocations().isEmpty()) {
                view.put("shelter", enricher.shelter(r)); // where the bed is held
            }
        } else if (r.assignedTo(caller.id())) {
            if (!ride) {
                view.put("pickup_otp", r.getPickupOtp()); // a volunteer shows it at each organisation
            }
            view.put("pickups", enricher.pickups(r));
        } else if (!(AuthUser.ORGANISATION.equals(caller.role()) && ownsAnyResource(caller, r))) {
            throw ApiException.forbidden("not your request");
        }
        boolean requester = caller.id().equals(r.getUserId());
        if (!requester || r.getAcceptedAt() != null) {
            view.put("volunteer", enricher.volunteer(r));
        }
        return view;
    }

    private boolean ownsAnyResource(AuthUser org, EmergencyRequest r) {
        for (Allocation a : r.getAllocations()) {
            try {
                if (org.id().equals(storage.get(a.getResourceId(), Resource.class).value().getProviderOrgId())) {
                    return true;
                }
            } catch (NotFoundException e) {
                // resource gone: it cannot be theirs
            }
        }
        return false;
    }
}
