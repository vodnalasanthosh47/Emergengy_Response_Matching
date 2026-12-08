package com.spe.request.controllers;

import com.spe.request.models.api.GuestList;
import com.spe.request.models.api.HandoverList;
import com.spe.request.models.api.PastHandoverList;
import com.spe.request.security.AuthUser;
import com.spe.request.services.HandoverListService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** What an organisation has to do next. */
@RestController
public class OrganisationController {

    private final HandoverListService handovers;

    public OrganisationController(HandoverListService handovers) {
        this.handovers = handovers;
    }

    /** Pending pickups from, and shelter bookings at, the caller's resources. */
    @GetMapping("/handovers")
    public HandoverList handovers(@AuthenticationPrincipal Jwt jwt) {
        return handovers.list(AuthUser.from(jwt));
    }

    /** Guests checked in at the caller's shelters right now. */
    @GetMapping("/handovers/guests")
    public GuestList guests(@AuthenticationPrincipal Jwt jwt) {
        return handovers.guests(AuthUser.from(jwt));
    }

    /** Handovers already done at the caller's resources, newest first. */
    @GetMapping("/handovers/history")
    public PastHandoverList history(@AuthenticationPrincipal Jwt jwt) {
        return handovers.history(AuthUser.from(jwt));
    }
}
