package com.spe.notification.services;

/** The stream scopes a ticket can carry (N8). */
public final class Scopes {

    /** The person's own event stream (any role). */
    public static final String EVENTS = "events";
    /** The volunteer's GPS WebSocket. */
    public static final String GPS = "gps";
    /** A user's live view of one request: "tracking:{request_id}". */
    public static final String TRACKING_PREFIX = "tracking:";

    private Scopes() {}

    public static String tracking(String requestId) {
        return TRACKING_PREFIX + requestId;
    }
}
