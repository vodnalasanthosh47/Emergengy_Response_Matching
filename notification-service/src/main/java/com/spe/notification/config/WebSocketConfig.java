package com.spe.notification.config;

import com.spe.notification.websocket.GpsWebSocketHandler;
import com.spe.notification.websocket.TicketHandshakeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** The volunteers' GPS socket at /tracking/ws, authenticated during the handshake. */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final GpsWebSocketHandler handler;
    private final TicketHandshakeInterceptor auth;
    private final AppProperties props;

    public WebSocketConfig(GpsWebSocketHandler handler, TicketHandshakeInterceptor auth, AppProperties props) {
        this.handler = handler;
        this.auth = auth;
        this.props = props;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/tracking/ws")
                .addInterceptors(auth)
                .setAllowedOriginPatterns(props.streams().allowedOrigins().toArray(String[]::new));
    }
}
