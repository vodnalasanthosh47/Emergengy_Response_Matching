package com.spe.resource.models.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /auth/password/reset. */
public record ResetPasswordRequest(@NotBlank String resetToken,
                                   @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String newPassword) {}
