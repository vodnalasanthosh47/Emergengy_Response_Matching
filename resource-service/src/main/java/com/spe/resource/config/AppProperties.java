package com.spe.resource.config;

import jakarta.validation.Valid;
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
                            @Valid @NotNull Auth auth,
                            @Valid @NotNull PasswordReset passwordReset) {

    /** Where the Coordinator is, and the shared secret for its internal API. */
    public record Coordinator(@NotBlank String url,
                              @NotBlank String internalToken,
                              @NotNull Duration timeout) {}

    /** Login tokens. The secret is shared by every service that checks tokens. */
    public record Jwt(@NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
                      @NotNull Duration tokenTtl,
                      @NotNull Duration tokenCacheTtl) {}

    /** How the storage client retries and how much a query may return per shard. */
    public record Storage(@Min(1) int casRetries,
                          @NotNull Duration retryBackoff,
                          @Min(1) int queryLimit) {}

    /** Registration rules. */
    public record Auth(@NotNull Duration emailClaimStale) {}

    /**
     * Forgot password (R10): how long an emailed code is valid, wrong guesses allowed per code,
     * how soon a new code may be sent, how long the reset token from a verified code lasts, and
     * the sender address of the email.
     */
    public record PasswordReset(@NotNull Duration codeTtl,
                                @Min(1) int maxAttempts,
                                @NotNull Duration resendAfter,
                                @NotNull Duration tokenTtl,
                                @NotBlank String mailFrom) {}
}
