package com.spe.resource.models.profile;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * PUT /me. Every field is optional; only the ones present are changed. lat and lng come together.
 * transportSeats and totalCapacity are for volunteers. A password change needs both passwords.
 */
public record UpdateProfileRequest(
        @Size(max = 100) String name,
        @Size(max = 50) String contact,
        @Size(max = 500) String pushToken,
        @DecimalMin("-90") @DecimalMax("90") Double lat,
        @DecimalMin("-180") @DecimalMax("180") Double lng,
        String place,
        @Min(0) Integer transportSeats,
        @Positive Double totalCapacity,
        String oldPassword,
        @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String newPassword) {

    public boolean changesPassword() {
        return newPassword != null;
    }

    public boolean changesLocation() {
        return lat != null || lng != null;
    }
}
