package com.spe.matching.messaging;

/** The exchanges and queues this service uses (defined in the broker's definitions file). */
public final class Queues {

    /** Where request.created messages are published (by the Request Service, and by the retry queues). */
    public static final String REQUESTS_EXCHANGE = "requests.exchange";
    public static final String REQUEST_CREATED = "request.created";

    /** The work queue every replica consumes. */
    public static final String MATCHING_REQUESTS = "matching.requests";

    /** Delay queues: each holds messages for its TTL, then dead-letters them back to request.created. */
    public static final String RETRY_30S = "matching.retry.30s";
    public static final String RETRY_2M = "matching.retry.2m";
    public static final String RETRY_5M = "matching.retry.5m";

    /** Parking lot for messages that kept failing; inspected by hand. */
    public static final String DEAD = "matching.dead";

    /** Status events for people: routing key "notify.{recipientType}.{recipientId}". */
    public static final String NOTIFICATIONS_EXCHANGE = "notification.exchange";
    public static final String NOTIFICATIONS_UNROUTED = "notification.unrouted";

    /** The default exchange: the routing key is a queue name. */
    public static final String DEFAULT_EXCHANGE = "";

    /** Header counting how many times processing a message has failed. */
    public static final String ERRORS_HEADER = "x-errors";
    public static final String LAST_ERROR_HEADER = "x-last-error";

    private Queues() {}
}
