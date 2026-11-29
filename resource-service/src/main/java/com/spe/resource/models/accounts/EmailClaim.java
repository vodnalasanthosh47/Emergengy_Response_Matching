package com.spe.resource.models.accounts;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/** Says which account owns an email (SCHEMA.md §6). Key: email:{h[0:8]}:{h}. */
public record EmailClaim(@JsonProperty("email_key") String emailKey, String accountId, Instant claimedAt) {}
