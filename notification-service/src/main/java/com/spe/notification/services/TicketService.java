package com.spe.notification.services;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.models.api.TicketResponse;
import com.spe.notification.security.AuthUser;
import com.spe.notification.security.StreamTickets;
import org.springframework.stereotype.Service;

/**
 * Issues stream tickets (N8) after checking the scope fits the caller: anyone may open their own
 * event stream, only volunteers the GPS socket, and only the owner may follow a request live.
 * Ownership is checked here and again when the tracking stream opens.
 */
@Service
public class TicketService {

    private final StreamTickets tickets;
    private final RequestAccess requests;

    public TicketService(StreamTickets tickets, RequestAccess requests) {
        this.tickets = tickets;
        this.requests = requests;
    }

    public TicketResponse issue(AuthUser user, String scope) {
        if (scope.equals(Scopes.GPS)) {
            requireRole(user, AuthUser.VOLUNTEER);
        } else if (scope.startsWith(Scopes.TRACKING_PREFIX)) {
            requireRole(user, AuthUser.USER);
            requests.requireOwner(user, scope.substring(Scopes.TRACKING_PREFIX.length()));
        } else if (!scope.equals(Scopes.EVENTS)) {
            throw ApiException.badRequest("unknown scope: " + scope);
        }
        return new TicketResponse(tickets.issue(user, scope), tickets.ttl().toSeconds());
    }

    private static void requireRole(AuthUser user, String role) {
        if (!role.equals(user.role())) {
            throw ApiException.forbidden("not allowed for your role");
        }
    }
}
