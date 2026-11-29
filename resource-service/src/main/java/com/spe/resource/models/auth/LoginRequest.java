package com.spe.resource.models.auth;

import jakarta.validation.constraints.NotBlank;

/** POST /auth/login. */
public record LoginRequest(@NotBlank String email, @NotBlank String password) {

    public LoginRequest {
        email = email == null ? null : email.trim();
    }
}
