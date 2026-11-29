package com.spe.notification.controllers;

import com.spe.notification.models.api.TicketRequest;
import com.spe.notification.models.api.TicketResponse;
import com.spe.notification.security.AuthUser;
import com.spe.notification.services.TicketService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Trades a login token for a short-lived ticket that opens one stream (N8). */
@RestController
public class TicketController {

    private final TicketService tickets;

    public TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    /** {scope} → {ticket, expiresIn}; 400 unknown scope, 403 wrong role or not your request. */
    @PostMapping("/events/ticket")
    public TicketResponse ticket(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TicketRequest body) {
        return tickets.issue(AuthUser.from(jwt), body.scope());
    }
}
