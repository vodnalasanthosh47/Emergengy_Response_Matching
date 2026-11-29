package com.spe.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Every setting of the service, read from application.yml (which reads environment variables).
 * Validated at startup: a missing or bad value stops the service instead of failing later.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(String podId,
                            @Valid @NotNull Coordinator coordinator,
                            @Valid @NotNull Jwt jwt,
                            @Valid @NotNull Storage storage,
                            @Valid @NotNull Messaging messaging,
                            @Valid @NotNull Streams streams) {

    /** Where the Coordinator is, and the shared secret for its internal API. */
    public record Coordinator(@NotBlank String url,
                              @NotBlank String internalToken,
                              @NotNull Duration timeout) {}

    /** Login tokens are checked here; stream tickets are issued and checked here (C5, N8). */
    public record Jwt(@NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
                      @NotNull Duration tokenCacheTtl,
                      @NotNull Duration ticketTtl) {}

    /** How the storage client retries and how much a query may return per shard. */
    public record Storage(@Min(1) int casRetries,
                          @NotNull Duration retryBackoff,
                          @Min(1) int queryLimit) {}

    /**
     * RabbitMQ. declareTopology creates the shared exchanges and queues this service uses, for
     * local runs without the broker definitions file; leave it off where definitions are loaded.
     * The per-pod queues are always declared here.
     */
    public record Messaging(@NotNull Duration confirmTimeout,
                            boolean declareTopology) {}

    /**
     * Open connections: the keep-alive period, how long an SSE stream stays open before the client
     * reconnects, how often a volunteer's position is saved, and which browser origins may open the
     * GPS WebSocket.
     */
    public record Streams(@NotNull Duration keepAlive,
                          @NotNull Duration streamTimeout,
                          @NotNull Duration snapshotInterval,
                          @NotNull List<String> allowedOrigins) {}
}
