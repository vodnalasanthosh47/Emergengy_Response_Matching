package com.spe.matching.config;

/**
 * The correlation ID (C11) that follows a request across services. A consumed message's
 * correlation_id is put in the logging context (MDC) under {@link #MDC_KEY}; calls to the
 * Coordinator send it as X-Request-Id and published messages carry it as their correlation_id.
 */
public final class Correlation {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";

    private Correlation() {}
}
