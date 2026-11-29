package com.spe.request.services;

import com.spe.request.config.AppProperties;
import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.api.Handover;
import com.spe.request.models.api.HandoverList;
import com.spe.request.models.api.PastHandover;
import com.spe.request.models.api.PastHandoverList;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.records.HandoverLogEntry;
import com.spe.request.models.records.Resource;
import com.spe.request.models.records.Volunteer;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.QueryResult;
import com.spe.request.models.storage.Stored;
import com.spe.request.repository.StorageRepository;
import com.spe.request.security.AuthUser;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The organisation's open handovers (Q15). A reservation stays in a resource's reservations map
 * until the goods are handed over or the beds taken, so the organisation's resources already list
 * every pending handover: one query for the resources, then one single-shard read per request.
 */
@Service
public class HandoverListService {

    private static final Set<RequestStatus> PICKUP_VISIBLE = Set.of(RequestStatus.MATCHED, RequestStatus.ACCEPTED, RequestStatus.IN_TRANSIT);
    private static final Set<RequestStatus> PICKUP_READY = Set.of(RequestStatus.ACCEPTED, RequestStatus.IN_TRANSIT);

    /** How many past handovers GET /handovers/history returns. */
    static final int HISTORY_LIMIT = 100;

    private final StorageRepository storage;
    private final RequestStore requests;
    private final int queryLimit;
    private final Duration checkinTimeout;

    public HandoverListService(StorageRepository storage, RequestStore requests, AppProperties props) {
        this.storage = storage;
        this.requests = requests;
        this.queryLimit = props.storage().queryLimit();
        this.checkinTimeout = props.maintenance().checkinTimeout();
    }

    /** GET /handovers: oldest match first. */
    public HandoverList list(AuthUser org) {
        QueryResult<Resource> resources = storage.query(
                Map.of("indexes.collection", "resource", "indexes.provider_org_id", org.id()), queryLimit, Resource.class);
        List<Handover> out = new ArrayList<>();
        for (Stored<Resource> res : resources.docs()) {
            res.value().getReservations().forEach((requestId, qty) ->
                    handover(res.key(), requestId, qty).ifPresent(out::add));
        }
        out.sort(Comparator.comparing(Handover::matchedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return new HandoverList(out, resources.partial(), resources.truncated());
    }

    /**
     * GET /handovers/history: every logged handover from the caller's resources, newest first, at
     * most HISTORY_LIMIT. One read per handover for the request's current state and volunteer.
     */
    public PastHandoverList history(AuthUser org) {
        QueryResult<Resource> resources = storage.query(
                Map.of("indexes.collection", "resource", "indexes.provider_org_id", org.id()), queryLimit, Resource.class);
        List<Map.Entry<String, HandoverLogEntry>> entries = new ArrayList<>();
        for (Stored<Resource> res : resources.docs()) {
            res.value().getHandoverLog().forEach(e -> entries.add(Map.entry(res.key(), e)));
        }
        entries.sort(Comparator.comparing((Map.Entry<String, HandoverLogEntry> e) -> e.getValue().at()).reversed());
        List<PastHandover> out = new ArrayList<>();
        for (Map.Entry<String, HandoverLogEntry> e : entries.subList(0, Math.min(entries.size(), HISTORY_LIMIT))) {
            pastHandover(e.getKey(), e.getValue()).ifPresent(out::add);
        }
        return new PastHandoverList(out, resources.partial(), resources.truncated() || entries.size() > HISTORY_LIMIT);
    }

    private Optional<PastHandover> pastHandover(String resourceId, HandoverLogEntry e) {
        EmergencyRequest r;
        try {
            r = requests.get(e.requestId());
        } catch (NotFoundException ex) {
            return Optional.empty();
        }
        Handover.Kind kind = r.getMode() == FulfilmentMode.DIRECT ? Handover.Kind.CHECKIN : Handover.Kind.PICKUP;
        return Optional.of(new PastHandover(kind, e.requestId(), resourceId, r.getType(), e.quantity(),
                r.getMeasuringMetric(), r.getStatus(), kind == Handover.Kind.PICKUP ? volunteerOf(r) : null, e.at()));
    }

    /** Empty if the request is gone or not waiting for this handover (e.g. being requeued or cancelled). */
    private Optional<Handover> handover(String resourceId, String requestId, double qty) {
        EmergencyRequest r;
        try {
            r = requests.get(requestId);
        } catch (NotFoundException e) {
            return Optional.empty();
        }
        if (r.getMode() == FulfilmentMode.DIRECT) {
            if (r.getStatus() != RequestStatus.MATCHED) {
                return Optional.empty();
            }
            return Optional.of(new Handover(Handover.Kind.CHECKIN, requestId, resourceId, r.getType(), qty,
                    r.getMeasuringMetric(), r.getStatus(), true, null, r.getMatchedAt(),
                    r.getMatchedAt() == null ? null : r.getMatchedAt().plus(checkinTimeout)));
        }
        if (!PICKUP_VISIBLE.contains(r.getStatus())) {
            return Optional.empty();
        }
        return Optional.of(new Handover(Handover.Kind.PICKUP, requestId, resourceId, r.getType(), qty,
                r.getMeasuringMetric(), r.getStatus(), PICKUP_READY.contains(r.getStatus()),
                volunteerOf(r), r.getMatchedAt(), null));
    }

    private Handover.Contact volunteerOf(EmergencyRequest r) {
        if (r.getAssignedVolunteerId() == null) {
            return null;
        }
        try {
            Volunteer v = storage.get(r.getAssignedVolunteerId(), Volunteer.class).value();
            return new Handover.Contact(v.getName(), v.getContact());
        } catch (NotFoundException e) {
            return null;
        }
    }
}
