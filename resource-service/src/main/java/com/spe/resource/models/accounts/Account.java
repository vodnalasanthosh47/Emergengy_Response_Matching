package com.spe.resource.models.accounts;

import com.spe.resource.models.StoredValue;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Fields every account has (SCHEMA.md §3–5). Subclasses add their own ID field and extras.
 * Unknown fields are preserved (StoredValue).
 */
@Getter
@Setter
public abstract class Account extends StoredValue {

    private String name;
    private String email;
    private String passwordHash;
    private long tokenVersion;
    private String pushToken;
    private String contact;
    private Location location;
    private Instant createdAt;
    private PasswordReset passwordReset; // set while a forgot-password code is outstanding

    /** The account's key, e.g. "user:3f2a9c1e:3f2a9c1e-…". */
    public abstract String id();
}
