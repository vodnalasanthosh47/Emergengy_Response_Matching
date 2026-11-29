package com.spe.resource.services;

import com.spe.resource.config.AppProperties;
import com.spe.resource.exceptions.AlreadyExistsException;
import com.spe.resource.exceptions.ApiException;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.models.accounts.EmailClaim;
import com.spe.resource.repository.StorageRepository;
import com.spe.resource.services.domain.Keys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Email uniqueness without searching every shard (R2). Each email has one claim record at a key
 * derived from the email itself, so every registration with that email races to create the same
 * record, and storage lets exactly one create win.
 */
@Service
public class EmailClaimService {

    private final StorageRepository storage;
    private final Clock clock;
    private final Duration stale;

    public EmailClaimService(StorageRepository storage, Clock clock, AppProperties props) {
        this.storage = storage;
        this.clock = clock;
        this.stale = props.auth().emailClaimStale();
    }

    /** Claims {@code email} for {@code accountId}, or throws 409 if someone else owns it. */
    public void claim(String email, String accountId) {
        String key = Keys.emailClaim(email);
        try {
            storage.create(key, new EmailClaim(key, accountId, now()));
            return;
        } catch (AlreadyExistsException e) {
            // someone has a claim: find out whether it is still valid
        }

        EmailClaim existing = storage.get(key, EmailClaim.class).value();
        if (existing.accountId().equals(accountId)) {
            return; // our own earlier attempt
        }
        if (accountExists(existing.accountId())) {
            throw ApiException.conflict("email already registered");
        }
        if (Duration.between(existing.claimedAt(), now()).compareTo(stale) < 0) {
            throw ApiException.conflict("registration in progress");
        }
        // The registration that claimed it crashed before creating its account: take the claim over,
        // unless someone else took it over first (then the version check makes this update re-read).
        storage.update(key, EmailClaim.class, c -> {
            if (!c.accountId().equals(existing.accountId())) {
                throw ApiException.conflict("email already registered");
            }
            return Optional.of(new EmailClaim(key, accountId, now()));
        });
    }

    /** The account that owns this email; NotFoundException if nobody has claimed it. */
    public String ownerOf(String email) {
        return storage.get(Keys.emailClaim(email), EmailClaim.class).value().accountId();
    }

    private boolean accountExists(String accountId) {
        try {
            storage.get(accountId, Map.class);
            return true;
        } catch (NotFoundException e) {
            return false;
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
