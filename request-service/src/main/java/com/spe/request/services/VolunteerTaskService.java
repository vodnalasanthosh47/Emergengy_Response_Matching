package com.spe.request.services;

import com.spe.request.exceptions.ApiException;
import com.spe.request.models.api.RespondBody;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.models.enums.FulfilmentMode;
import com.spe.request.models.enums.RequestStatus;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Updated;
import com.spe.request.security.AuthUser;
import com.spe.request.services.domain.Times;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** What the assigned volunteer does: answer the offer (Q2), start a trip with the passenger's code (Q5), deliver (Q6). */
@Service
public class VolunteerTaskService {

    private final RequestStore requests;
    private final RequeueService requeue;
    private final SettlementService settlement;
    private final OtpService otps;
    private final EventService events;
    private final Clock clock;
    private final RequestMetrics metrics;

    public VolunteerTaskService(RequestStore requests, RequeueService requeue, SettlementService settlement,
                                OtpService otps, EventService events, Clock clock, RequestMetrics metrics) {
        this.requests = requests;
        this.requeue = requeue;
        this.settlement = settlement;
        this.otps = otps;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Q2. ACCEPT a MATCHED offer; REJECT it (before accepting) or ABANDON it (after, before any
     * pickup): both send the request back to matching, without this volunteer.
     */
    public StatusResponse respond(AuthUser volunteer, String id, RespondBody.Action action) {
        EmergencyRequest req = requests.get(id);
        if (!req.assignedTo(volunteer.id())) {
            throw ApiException.forbidden("not your task");
        }
        switch (action) {
            case ACCEPT -> {
                return accept(volunteer, id, req);
            }
            case REJECT -> requeue.unassignAndRequeue(id, volunteer.id(), Set.of(RequestStatus.MATCHED));
            case ABANDON -> requeue.unassignAndRequeue(id, volunteer.id(), Set.of(RequestStatus.ACCEPTED));
        }
        return new StatusResponse(requests.get(id).getStatus());
    }

    private StatusResponse accept(AuthUser volunteer, String id, EmergencyRequest req) {
        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getStatus() == RequestStatus.ACCEPTED && r.assignedTo(volunteer.id())) {
                return Optional.empty();
            }
            if (r.getStatus() != RequestStatus.MATCHED || r.getMode() == FulfilmentMode.DIRECT || !r.assignedTo(volunteer.id())) {
                throw ApiException.conflict("this task can no longer be accepted");
            }
            r.setStatus(RequestStatus.ACCEPTED);
            r.setAcceptedAt(Times.now(clock));
            return Optional.of(r);
        });
        if (u.changed()) {
            events.notify(AuthUser.USER, req.getUserId(), "ACCEPTED", id);
        }
        return new StatusResponse(u.doc().value().getStatus());
    }

    /**
     * Q5. TRANSPORT only: the volunteer has picked the user up, proven by the pickup code the
     * passenger gives them (no organisation is there to confirm the handover).
     */
    public StatusResponse start(AuthUser volunteer, String id, String pickupOtp) {
        EmergencyRequest req = requests.get(id);
        if (req.getMode() != FulfilmentMode.SERVICE || !req.assignedTo(volunteer.id())) {
            throw ApiException.forbidden("not your transport task");
        }
        if (req.getStatus() == RequestStatus.IN_TRANSIT) {
            return new StatusResponse(RequestStatus.IN_TRANSIT); // a retry
        }
        if (req.getStatus() != RequestStatus.ACCEPTED) {
            throw ApiException.conflict("accept the task before starting the trip");
        }
        otps.verify(id, OtpService.Field.PICKUP, pickupOtp);

        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getMode() != FulfilmentMode.SERVICE || !r.assignedTo(volunteer.id())) {
                throw ApiException.forbidden("not your transport task");
            }
            if (r.getStatus() == RequestStatus.IN_TRANSIT) {
                return Optional.empty();
            }
            if (r.getStatus() != RequestStatus.ACCEPTED) {
                throw ApiException.conflict("accept the task before starting the trip");
            }
            r.setStatus(RequestStatus.IN_TRANSIT);
            r.setInTransitAt(Times.now(clock));
            return Optional.of(r);
        });
        if (u.changed()) {
            events.notify(AuthUser.USER, u.doc().value().getUserId(), "EN_ROUTE", id);
        }
        return new StatusResponse(u.doc().value().getStatus());
    }

    /**
     * Q6. The volunteer enters the user's delivery_otp at drop-off. The request is marked COMPLETED
     * (flagged for settlement) first, then the volunteer is freed and credited with a run.
     */
    public StatusResponse deliver(AuthUser volunteer, String id, String deliveryOtp) {
        EmergencyRequest req = requests.get(id);
        if (!req.assignedTo(volunteer.id()) || req.getMode() == FulfilmentMode.DIRECT) {
            throw ApiException.forbidden("not your delivery");
        }
        if (req.getStatus() == RequestStatus.COMPLETED) {
            settlement.finishRelease(id); // a retry: make sure the settlement finished
            return new StatusResponse(RequestStatus.COMPLETED);
        }
        if (req.getStatus() != RequestStatus.IN_TRANSIT) {
            throw ApiException.conflict("the goods have not been picked up yet");
        }
        otps.verify(id, OtpService.Field.DELIVERY, deliveryOtp);

        Updated<EmergencyRequest> u = requests.update(id, r -> {
            if (r.getStatus() == RequestStatus.COMPLETED) {
                return Optional.empty();
            }
            if (r.getStatus() != RequestStatus.IN_TRANSIT) {
                throw ApiException.conflict("the request is no longer in transit");
            }
            r.setStatus(RequestStatus.COMPLETED);
            r.setCompletedAt(Times.now(clock));
            r.setReleasePending(true);
            return Optional.of(r);
        });
        settlement.finishRelease(id);
        if (u.changed()) {
            metrics.finished(req, "COMPLETED");
            events.notify(AuthUser.USER, req.getUserId(), "COMPLETED", id);
        }
        return new StatusResponse(RequestStatus.COMPLETED);
    }
}
