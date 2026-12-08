package com.spe.request.controllers;

import com.spe.request.models.api.DeliveryOtpBody;
import com.spe.request.models.api.StartTripBody;
import com.spe.request.models.api.RespondBody;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.security.AuthUser;
import com.spe.request.services.RequestViewService;
import com.spe.request.services.VolunteerTaskService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The volunteer's side: active tasks, answering an offer, starting a trip, delivering. */
@RestController
public class TaskController {

    private final RequestViewService views;
    private final VolunteerTaskService tasks;

    public TaskController(RequestViewService views, VolunteerTaskService tasks) {
        this.views = views;
        this.tasks = tasks;
    }

    @GetMapping("/tasks")
    public List<Map<String, Object>> active(@AuthenticationPrincipal Jwt jwt) {
        return views.tasks(AuthUser.from(jwt));
    }

    /** {action: ACCEPT | REJECT | ABANDON} */
    /** Tasks you accepted that have ended (completed or cancelled), newest first. */
    @GetMapping("/tasks/history")
    public List<Map<String, Object>> history(@AuthenticationPrincipal Jwt jwt) {
        return views.pastTasks(AuthUser.from(jwt));
    }

    @PostMapping("/requests/{id}/respond")
    public StatusResponse respond(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody RespondBody body) {
        return tasks.respond(AuthUser.from(jwt), id, body.action());
    }

    @PostMapping("/requests/{id}/start")
    public StatusResponse start(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody StartTripBody body) {
        return tasks.start(AuthUser.from(jwt), id, body.pickupOtp());
    }

    @PostMapping("/requests/{id}/deliver")
    public StatusResponse deliver(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody DeliveryOtpBody body) {
        return tasks.deliver(AuthUser.from(jwt), id, body.deliveryOtp());
    }
}
