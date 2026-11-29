package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/** POST /requests/{id}/pickup: entered by the organisation handing over the goods. */
public record PickupBody(@JsonProperty("resource_id") @NotBlank String resourceId,
                         @JsonProperty("pickup_otp") @NotBlank String pickupOtp) {}
