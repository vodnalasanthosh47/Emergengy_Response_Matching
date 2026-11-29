package com.spe.notification.websocket;

import com.spe.notification.models.messages.GpsFrame;
import com.spe.notification.security.AuthUser;
import com.spe.notification.services.GpsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * WS /tracking/ws (N5): the volunteer app sends {"lat", "lng"} every minute while on duty, and
 * {"request_id", "lat", "lng"} every few seconds per active task. Nothing is sent back.
 */
@Component
public class GpsWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(GpsWebSocketHandler.class);
    private static final String SESSION_ATTRIBUTE = "gps";
    /** Frames are tiny; anything bigger is not from our app. */
    private static final int MAX_FRAME_BYTES = 1024;

    private final GpsService gps;
    private final JsonMapper json;

    public GpsWebSocketHandler(GpsService gps, JsonMapper json) {
        this.gps = gps;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        AuthUser user = (AuthUser) session.getAttributes().get(TicketHandshakeInterceptor.USER_ATTRIBUTE);
        session.setTextMessageSizeLimit(MAX_FRAME_BYTES);
        session.getAttributes().put(SESSION_ATTRIBUTE, gps.open(user.id()));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        GpsService.Session state = (GpsService.Session) session.getAttributes().get(SESSION_ATTRIBUTE);
        try {
            gps.handle(state, json.readValue(message.getPayload(), GpsFrame.class));
        } catch (JacksonException e) {
            log.debug("unreadable GPS frame from {} ignored", state.volunteerId());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        GpsService.Session state = (GpsService.Session) session.getAttributes().get(SESSION_ATTRIBUTE);
        if (state != null) {
            gps.close(state);
        }
    }
}
