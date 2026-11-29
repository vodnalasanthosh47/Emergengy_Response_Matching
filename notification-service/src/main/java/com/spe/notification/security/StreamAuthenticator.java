package com.spe.notification.security;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.exceptions.NotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collection;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Who is opening a stream (C5 requireStreamAuth). Native apps may send their login token in the
 * Authorization header (already checked by the security chain, tokenVersion included); browsers
 * send ?ticket=, checked here: signature, expiry, scope, role, and that the account's tokenVersion
 * has not moved on since (a password change closes the door to new streams too).
 */
@Component
public class StreamAuthenticator {

    public static final String TICKET_PARAM = "ticket";

    private final StreamTickets tickets;
    private final TokenVersions versions;

    public StreamAuthenticator(StreamTickets tickets, TokenVersions versions) {
        this.tickets = tickets;
        this.versions = versions;
    }

    /** 401 without valid credentials, 403 for a role not in {@code roles} (empty = any role). */
    public AuthUser authenticate(HttpServletRequest request, String scope, Collection<String> roles) {
        AuthUser user = fromHeader();
        if (user == null) {
            String ticket = request.getParameter(TICKET_PARAM);
            if (ticket == null || ticket.isBlank()) {
                throw ApiException.unauthorized("authentication required");
            }
            user = tickets.verify(ticket, scope);
            checkVersion(user);
        }
        if (!roles.isEmpty() && !roles.contains(user.role())) {
            throw ApiException.forbidden("not allowed for your role");
        }
        return user;
    }

    private static AuthUser fromHeader() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken token ? AuthUser.from(token.getToken()) : null;
    }

    private void checkVersion(AuthUser user) {
        try {
            if (user.tokenVersion() < versions.current(user.id())) {
                throw ApiException.unauthorized("token revoked");
            }
        } catch (NotFoundException e) {
            throw ApiException.unauthorized("account no longer exists");
        }
    }
}
