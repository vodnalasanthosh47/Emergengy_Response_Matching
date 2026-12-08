package com.spe.resource.models.auth;

import com.spe.resource.models.enums.AccountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * POST /auth/register. Every account gives an address (lat/lng; AuthService checks it, with one
 * clear message). It can be changed later with PUT /me. totalCapacity (kg) and transportSeats are
 * for volunteers only; rules that depend on userType are checked in AuthService.
 */
public record RegisterRequest(
        @NotNull AccountType userType,
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 50) String contact,
        @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String password, // bcrypt reads 72 bytes
        @DecimalMin("-90") @DecimalMax("90") Double lat,
        @DecimalMin("-180") @DecimalMax("180") Double lng,
        String place,
        Double totalCapacity,
        Integer transportSeats) {

    /** Runs before validation: pasted emails often carry stray spaces. */
    public RegisterRequest {
        email = email == null ? null : email.trim();
    }
}
