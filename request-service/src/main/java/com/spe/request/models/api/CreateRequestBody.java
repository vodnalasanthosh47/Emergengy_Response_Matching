package com.spe.request.models.api;

import com.spe.request.models.Point;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

/**
 * POST /requests. destination is required for TRANSPORT and ignored otherwise; item (a medicine's
 * catalogue id) is required for MEDICINE and not allowed otherwise; needsRide (SHELTER only) asks for a
 * ride to the shelter once a bed is held.
 */
public record CreateRequestBody(
        @NotBlank String type,
        @NotNull @Positive Double quantityRequired,
        @NotBlank String measuringMetric,
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
        String place,
        @Size(max = 20) List<Map<String, Object>> details,
        @Valid Point destination,
        Boolean needsRide,
        String item) {}
