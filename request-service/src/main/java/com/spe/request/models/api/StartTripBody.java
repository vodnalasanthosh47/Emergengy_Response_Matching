package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/** POST /requests/{id}/start: the pickup code the passenger gives the driver when they get in. */
public record StartTripBody(@JsonProperty("pickup_otp") @NotBlank String pickupOtp) {}
