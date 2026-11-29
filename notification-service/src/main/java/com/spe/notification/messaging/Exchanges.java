package com.spe.notification.messaging;

/** The exchanges and queues this service uses (shared ones are in the broker's definitions file). */
public final class Exchanges {

    /** Events for people, routing key "notify.{recipientType}.{recipientId}" (topic). */
    public static final String NOTIFICATIONS = "notification.exchange";
    /** Where events nobody is bound for go (fanout), and the queue behind it. */
    public static final String NOTIFICATIONS_UNROUTED = "notification.unrouted";
    public static final String PUSH_QUEUE = "notification.push";

    /** Live GPS frames, routing key "tracking.{request_id}" (topic, transient). */
    public static final String LIVE_TRACKING = "live_tracking.exchange";

    /** The default exchange: the routing key is a queue name. */
    public static final String DEFAULT = "";

    private Exchanges() {}

    public static String notifyKey(String recipientKey) {
        return "notify." + recipientKey;
    }

    public static String trackingKey(String requestId) {
        return "tracking." + requestId;
    }
}
