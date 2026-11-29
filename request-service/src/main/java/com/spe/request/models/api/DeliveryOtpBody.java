package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/** POST /requests/{id}/deliver and /checkin: the OTP the user shows. */
public record DeliveryOtpBody(@JsonProperty("delivery_otp") @NotBlank String deliveryOtp) {}
