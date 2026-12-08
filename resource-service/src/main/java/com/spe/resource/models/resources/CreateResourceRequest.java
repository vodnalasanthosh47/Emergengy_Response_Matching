package com.spe.resource.models.resources;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * POST /resources. type is checked in the service (WATER, FOOD, MEDICINE or SHELTER), so a wrong
 * value gets a clear message rather than "invalid JSON body". item is the medicine's catalogue id:
 * required for MEDICINE, not allowed otherwise.
 */
public record CreateResourceRequest(
        @NotBlank String type,
        @JsonProperty("is_mobile") @NotNull Boolean isMobile,
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
        String place,
        @NotNull @Positive Double totalQuantity,
        @NotBlank String measuringMetric,
        String item) {}
