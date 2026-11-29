package com.spe.resource.models.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** POST /auth/password/forgot. */
public record ForgotPasswordRequest(@NotBlank @Email String email) {

    public ForgotPasswordRequest {
        email = email == null ? null : email.trim();
    }
}
