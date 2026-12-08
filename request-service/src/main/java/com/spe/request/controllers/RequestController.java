package com.spe.request.controllers;

import com.spe.request.models.api.CreateRequestBody;
import com.spe.request.models.api.CreatedResponse;
import com.spe.request.models.api.RequestList;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.security.AuthUser;
import com.spe.request.services.RequestCreationService;
import com.spe.request.services.RequestViewService;
import com.spe.request.services.UserRequestService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A user's requests: create, list, view, cancel, retry, leave a shelter. (View is open to every party involved.) */
@RestController
@RequestMapping("/requests")
public class RequestController {

    private final RequestCreationService creation;
    private final RequestViewService views;
    private final UserRequestService userActions;

    public RequestController(RequestCreationService creation, RequestViewService views, UserRequestService userActions) {
        this.creation = creation;
        this.views = views;
        this.userActions = userActions;
    }

    /** 201 once saved and handed to matching; 202 if saved but the broker is down (it is sent later). */
    @PostMapping
    public ResponseEntity<CreatedResponse> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequestBody body) {
        RequestCreationService.Created c = creation.create(AuthUser.from(jwt), body);
        return ResponseEntity.status(c.published() ? HttpStatus.CREATED : HttpStatus.ACCEPTED).body(c.response());
    }

    @GetMapping
    public RequestList mine(@AuthenticationPrincipal Jwt jwt) {
        return views.mine(AuthUser.from(jwt));
    }

    @GetMapping("/{id}")
    public Map<String, Object> view(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return views.view(AuthUser.from(jwt), id);
    }

    @PostMapping("/{id}/cancel")
    public StatusResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return userActions.cancel(AuthUser.from(jwt), id);
    }

    /** A shelter guest leaves and gives the beds back. */
    @PostMapping("/{id}/checkout")
    public StatusResponse checkout(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return userActions.checkout(AuthUser.from(jwt), id);
    }

    @PostMapping("/{id}/retry")
    public StatusResponse retry(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return userActions.retry(AuthUser.from(jwt), id);
    }
}
