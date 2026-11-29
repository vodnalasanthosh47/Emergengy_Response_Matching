package com.spe.notification.websocket;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.security.AuthUser;
import com.spe.notification.security.StreamAuthenticator;
import com.spe.notification.services.Scopes;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Authenticates the GPS socket before it opens (N5): a "gps" ticket (or a login token in the
 * header) belonging to a volunteer. Refused handshakes get a plain 401/403.
 */
@Component
public class TicketHandshakeInterceptor implements HandshakeInterceptor {

    public static final String USER_ATTRIBUTE = "user";

    private final StreamAuthenticator auth;

    public TicketHandshakeInterceptor(StreamAuthenticator auth) {
        this.auth = auth;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servlet)) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }
        try {
            AuthUser user = auth.authenticate(servlet.getServletRequest(), Scopes.GPS, List.of(AuthUser.VOLUNTEER));
            attributes.put(USER_ATTRIBUTE, user);
            return true;
        } catch (ApiException e) {
            response.setStatusCode(e.getStatus());
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception ex) {
    }
}
