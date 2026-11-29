package com.spe.resource.models.accounts;

import java.time.Instant;

/**
 * A pending password reset on an account (R10): the bcrypt hash of the emailed code (never the
 * code itself), when it stops working, wrong guesses so far, and when it was sent (for the resend
 * limit). Removed once the code is used or used up.
 */
public record PasswordReset(String codeHash, Instant expiresAt, int attempts, Instant sentAt) {

    public PasswordReset withAttempt() {
        return new PasswordReset(codeHash, expiresAt, attempts + 1, sentAt);
    }
}
