package com.spe.resource.models.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** POST /auth/password/verify. */
public record VerifyResetCodeRequest(@NotBlank String email,
                                     @NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String code) {

    public VerifyResetCodeRequest {
        email = email == null ? null : email.trim();
        code = code == null ? null : code.trim();
    }
}
