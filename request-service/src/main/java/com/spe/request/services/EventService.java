package com.spe.request.services;

import com.spe.request.config.AppProperties;
import com.spe.request.exceptions.ApiException;
import com.spe.request.messaging.Exchanges;
import com.spe.request.messaging.MessagePublisher;
import com.spe.request.messaging.PublishFailedException;
import com.spe.request.models.records.Resource;
import com.spe.request.models.requests.Allocation;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Everything this service sends over RabbitMQ (C6, Q11). Nothing here ever fails the caller: a
 * request.created that does not get through is republished by the maintenance loop, and a
 * notification is best-effort (clients re-read state when their stream reconnects).
 */
@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    private final MessagePublisher publisher;
    private final StorageRepository storage;
    private final Clock clock;
    private final int publishAttempts;

    public EventService(MessagePublisher publisher, StorageRepository storage, Clock clock, AppProperties props) {
        this.publisher = publisher;
        this.storage = storage;
        this.clock = clock;
        this.publishAttempts = props.messaging().publishAttempts();
    }

    /** Hands the request to the Matching Service. True once the broker has confirmed it. */
    public boolean publishRequestCreated(EmergencyRequest r) {
        Map<String, Object> msg = Map.of("request_id", r.getRequestId(), "type", r.getType(),
                "geoCell", r.getLocation().geoCell());
        for (int attempt = 1; attempt <= publishAttempts; attempt++) {
            try {
                publisher.publish(Exchanges.REQUESTS, Exchanges.REQUEST_CREATED, msg);
                return true;
            } catch (PublishFailedException e) {
                log.warn("request.created for {} not published (attempt {}): {}", r.getRequestId(), attempt, e.getMessage());
            }
        }
        return false;
    }

    /** One event for one person, routed by "notify.{recipientType}.{recipientId}". */
    public void notify(String recipientType, String recipientId, String event, Map<String, Object> payload) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("recipientType", recipientType);
        msg.put("recipientId", recipientId);
        msg.put("event", event);
        msg.put("payload", payload);
        msg.put("at", Times.now(clock));
        try {
            publisher.publish(Exchanges.NOTIFICATIONS, "notify." + recipientType + "." + recipientId, msg);
        } catch (PublishFailedException e) {
            log.warn("notification {} to {} dropped: {}", event, recipientId, e.getMessage());
        }
    }

    public void notify(String recipientType, String recipientId, String event, String requestId) {
        notify(recipientType, recipientId, event, Map.of("request_id", requestId));
    }

    /** Q11: the volunteer, every organisation whose stock is involved, and the user. */
    public void notifyParticipants(EmergencyRequest req, String event) {
        String id = req.getRequestId();
        if (req.getAssignedVolunteerId() != null) {
            notify(AuthUser.VOLUNTEER, req.getAssignedVolunteerId(), event, id);
        }
        for (String org : organisationsOf(req)) {
            notify(AuthUser.ORGANISATION, org, event, id);
        }
        notify(AuthUser.USER, req.getUserId(), event, id);
    }

    /** Every organisation whose stock the request used (for a shelter booking: the shelter). */
    public void notifyOrganisations(EmergencyRequest req, String event) {
        for (String org : organisationsOf(req)) {
            notify(AuthUser.ORGANISATION, org, event, req.getRequestId());
        }
    }

    private Set<String> organisationsOf(EmergencyRequest req) {
        Set<String> orgs = new LinkedHashSet<>();
        for (Allocation a : req.getAllocations()) {
            try {
                orgs.add(storage.get(a.getResourceId(), Resource.class).value().getProviderOrgId());
            } catch (ApiException e) {
                log.warn("cannot notify the owner of {}: {}", a.getResourceId(), e.getMessage());
            }
        }
        return orgs;
    }
}
