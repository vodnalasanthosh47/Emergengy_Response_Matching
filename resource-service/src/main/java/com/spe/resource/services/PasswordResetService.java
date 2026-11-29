package com.spe.resource.services;

import com.spe.resource.config.AppProperties;
import com.spe.resource.exceptions.ApiException;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.models.accounts.Account;
import com.spe.resource.models.accounts.PasswordReset;
import com.spe.resource.models.auth.AuthResponse;
import com.spe.resource.models.enums.AccountType;
import com.spe.resource.models.storage.Stored;
import com.spe.resource.models.storage.Updated;
import com.spe.resource.repository.StorageRepository;
import com.spe.resource.security.JwtService;
import com.spe.resource.security.ResetTokens;
import com.spe.resource.security.TokenVersions;
import com.spe.resource.services.mail.MailFailedException;
import com.spe.resource.services.mail.Mailer;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Forgot password (R10), in three steps:
 * <ol>
 *   <li>forgot: email a 6-digit code (only its hash is stored, valid for RESET_CODE_TTL);</li>
 *   <li>verify: the right code gives a short-lived reset token, and the code is used up;</li>
 *   <li>reset: the token sets the new password and raises tokenVersion, logging out every device.</li>
 * </ol>
 * Unknown emails get the same answers as known ones, so this cannot be used to find out who has
 * an account.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final String BAD_CODE = "invalid or expired code";

    private final SecureRandom random = new SecureRandom();
    private final StorageRepository storage;
    private final EmailClaimService emails;
    private final PasswordEncoder passwords;
    private final Mailer mailer;
    private final ResetTokens resetTokens;
    private final JwtService loginTokens;
    private final TokenVersions versions;
    private final Clock clock;
    private final AppProperties.PasswordReset cfg;

    public PasswordResetService(StorageRepository storage, EmailClaimService emails, PasswordEncoder passwords,
                                Mailer mailer, ResetTokens resetTokens, JwtService loginTokens,
                                TokenVersions versions, Clock clock, AppProperties props) {
        this.storage = storage;
        this.emails = emails;
        this.passwords = passwords;
        this.mailer = mailer;
        this.resetTokens = resetTokens;
        this.loginTokens = loginTokens;
        this.versions = versions;
        this.clock = clock;
        this.cfg = props.passwordReset();
    }

    /** Step 1. Quietly does nothing for unknown emails, or if a code was sent less than RESET_RESEND_AFTER ago. */
    public void forgot(String email) {
        Optional<Stored<? extends Account>> found = find(email);
        if (found.isEmpty()) {
            return;
        }
        Stored<? extends Account> doc = found.get();
        Instant now = now();
        PasswordReset pending = doc.value().getPasswordReset();
        if (pending != null && now.isBefore(pending.sentAt().plus(cfg.resendAfter()))) {
            return;
        }

        String code = newCode();
        PasswordReset reset = new PasswordReset(passwords.encode(code), now.plus(cfg.codeTtl()), 0, now);
        update(doc.key(), a -> {
            a.setPasswordReset(reset);
            return Optional.of(a);
        });
        try {
            mailer.send(doc.value().getEmail(), "Your password reset code", body(doc.value().getName(), code));
        } catch (MailFailedException e) {
            log.error("reset code for {} not emailed", doc.key(), e);
            throw ApiException.unavailable("couldn't send the email, try again later");
        }
    }

    /** Step 2. The right code (once) gives a reset token; a wrong one counts, and the last allowed wrong one cancels the code. */
    public String verify(String email, String code) {
        Stored<? extends Account> doc = find(email).orElseThrow(() -> ApiException.badRequest(BAD_CODE));
        PasswordReset pending = doc.value().getPasswordReset();
        if (pending == null || !now().isBefore(pending.expiresAt())) {
            throw ApiException.badRequest(BAD_CODE);
        }

        if (passwords.matches(code, pending.codeHash())) {
            Updated<Account> used = update(doc.key(), a -> {
                if (a.getPasswordReset() == null || !a.getPasswordReset().codeHash().equals(pending.codeHash())) {
                    throw ApiException.badRequest(BAD_CODE); // used or replaced meanwhile
                }
                a.setPasswordReset(null);
                return Optional.of(a);
            });
            return resetTokens.issue(doc.key(), used.doc().value().getTokenVersion());
        }

        update(doc.key(), a -> {
            PasswordReset r = a.getPasswordReset();
            if (r == null || !r.codeHash().equals(pending.codeHash())) {
                return Optional.empty();
            }
            a.setPasswordReset(r.attempts() + 1 >= cfg.maxAttempts() ? null : r.withAttempt());
            return Optional.of(a);
        });
        throw ApiException.badRequest(BAD_CODE);
    }

    /** Step 3. Sets the new password; old login tokens and the reset token stop working. */
    public AuthResponse reset(String resetToken, String newPassword) {
        ResetTokens.Claims claims = resetTokens.verify(resetToken);
        String hash = passwords.encode(newPassword);
        Updated<Account> done;
        try {
            done = update(claims.accountId(), a -> {
                if (a.getTokenVersion() != claims.tokenVersion()) {
                    throw ApiException.badRequest("reset link already used, start again");
                }
                a.setPasswordHash(hash);
                a.setTokenVersion(a.getTokenVersion() + 1);
                a.setPasswordReset(null);
                return Optional.of(a);
            });
        } catch (NotFoundException e) {
            throw ApiException.badRequest("reset link expired, start again");
        }
        long tv = done.doc().value().getTokenVersion();
        versions.remember(claims.accountId(), tv);
        String role = AccountType.ofKey(claims.accountId()).jsonName();
        return new AuthResponse(claims.accountId(), loginTokens.issue(claims.accountId(), role, tv));
    }

    private Optional<Stored<? extends Account>> find(String email) {
        try {
            String id = emails.ownerOf(email);
            return Optional.of(storage.get(id, AccountType.ofKey(id).modelClass()));
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private Updated<Account> update(String id, Function<Account, Optional<Account>> change) {
        Class<Account> type = (Class<Account>) AccountType.ofKey(id).modelClass();
        return storage.update(id, type, change);
    }

    private String newCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    private String body(String name, String code) {
        return """
                Hi %s,

                Your password reset code is %s. It works once and expires in %d minutes.

                If you didn't ask to reset your password, ignore this email; your password stays the same.
                """.formatted(name, code, cfg.codeTtl().toMinutes());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
