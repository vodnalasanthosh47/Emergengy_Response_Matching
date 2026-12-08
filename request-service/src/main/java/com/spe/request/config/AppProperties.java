package com.spe.request.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
                            @Valid @NotNull Jwt jwt,
                            @Valid @NotNull Storage storage,
                            @Valid @NotNull Messaging messaging,
                            @Valid @NotNull Otp otp,
                            @Valid @NotNull Maintenance maintenance,
                            @Valid @NotNull Rides rides) {

    /** Where the Coordinator is, and the shared secret for its internal API. */
    public record Coordinator(@NotBlank String url,
                              @NotBlank String internalToken,
                              @NotNull Duration timeout) {}

    /** Login tokens (issued by the Resource Service; checked here). */
    public record Jwt(@NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
                      @NotNull Duration tokenCacheTtl) {}

    /** How the storage client retries and how much a query may return per shard. */
    public record Storage(@Min(1) int casRetries,
                          @NotNull Duration retryBackoff,
                          @Min(1) int queryLimit) {}

    /**
     * RabbitMQ publishing. declareExchanges creates the exchanges this service publishes to, for
     * local runs without the broker definitions file; leave it off where definitions are loaded.
     */
    public record Messaging(@Min(1) int publishAttempts,
                            @NotNull Duration confirmTimeout,
                            boolean declareExchanges) {}

    /** OTPs (C7): digits, and the lockout after repeated wrong guesses. */
    public record Otp(@Min(4) @Max(10) int length,
                      @Min(1) int maxFailures,
                      @NotNull Duration lock) {}

    /** The maintenance loop (Q14) and the timeouts it enforces. */
    public record Maintenance(boolean enabled,
                              @NotNull Duration interval,
                              @NotNull Duration sweepAge,
                              @NotNull Duration settleAge,
                              @NotNull Duration acceptTimeout,
                              @NotNull Duration pickupTimeout,
                              @NotNull Duration deliveryOverdue,
                              @NotNull Duration checkinTimeout) {}

    /** The ride linker: how often it gives held beds their ride, and cancels rides of ended bookings. */
    public record Rides(boolean enabled, @NotNull Duration interval) {}
}
