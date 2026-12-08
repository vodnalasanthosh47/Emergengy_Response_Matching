package com.spe.matching.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Every setting of the service, read from application.yml (which reads environment variables).
 * Validated at startup: a missing or bad value stops the service instead of failing later.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Valid @NotNull Coordinator coordinator,
                            @Valid @NotNull Storage storage,
                            @Valid @NotNull Messaging messaging,
                            @Valid @NotNull Matching matching) {

    /** Where the Coordinator is, and the shared secret for its internal API. */
    public record Coordinator(@NotBlank String url,
                              @NotBlank String internalToken,
                              @NotNull Duration timeout) {}

    /** How the storage client retries and how much a query may return per shard. */
    public record Storage(@Min(1) int casRetries,
                          @NotNull Duration retryBackoff,
                          @Min(1) int queryLimit) {}

    /**
     * RabbitMQ. maxMessageErrors: failures before a message is parked in matching.dead.
     * declareTopology creates the exchanges and queues this service uses, for local runs without
     * the broker definitions file; leave it off where definitions are loaded.
     */
    public record Messaging(@NotNull Duration confirmTimeout,
                            @Min(1) int maxMessageErrors,
                            boolean declareTopology) {}

    /**
     * The matching rules: how long to keep searching before UNFULFILLED, when a volunteer's
     * reported position is too old to trust, how many resources one delivery may collect from,
     * and the pickup OTP's length.
     */
    public record Matching(@NotNull Duration matchWindow,
                           @NotNull Duration locationStale,
                           @Min(1) int maxAllocations,
                           @Min(1) @Max(8) int maxSearchRing,
                           @Min(4) @Max(10) int otpLength,
                           @Valid @NotNull SupplyWatch supplyWatch) {}

    /**
     * How often to look for new supply (stock, volunteers) and re-queue waiting requests near it,
     * and how soon the same request may be re-queued early again.
     */
    public record SupplyWatch(boolean enabled, @NotNull Duration interval, @NotNull Duration cooldown) {}
}
