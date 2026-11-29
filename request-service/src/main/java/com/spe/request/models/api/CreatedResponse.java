package com.spe.request.models.api;

import com.fasterxml.jackson.annotation.JsonProperty;

/** The new request's ID and the OTP the user shows at drop-off or check-in. */
public record CreatedResponse(@JsonProperty("request_id") String requestId,
                              @JsonProperty("delivery_otp") String deliveryOtp) {}
