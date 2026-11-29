package com.spe.resource.models.auth;

/** A short-lived token that allows setting a new password once. */
public record ResetTokenResponse(String resetToken) {}
