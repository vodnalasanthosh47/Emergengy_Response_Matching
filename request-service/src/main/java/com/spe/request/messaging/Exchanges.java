package com.spe.request.messaging;

/** The exchanges this service publishes to (defined in the broker's definitions file). */
public final class Exchanges {

    /** Work for the Matching Service: routing key "request.created". */
    public static final String REQUESTS = "requests.exchange";
    public static final String REQUEST_CREATED = "request.created";

    /** Status events for people: routing key "notify.{recipientType}.{recipientId}". */
    public static final String NOTIFICATIONS = "notification.exchange";
    /** Where notifications nobody is listening for go (the push fallback). */
    public static final String NOTIFICATIONS_UNROUTED = "notification.unrouted";

    private Exchanges() {}
}
