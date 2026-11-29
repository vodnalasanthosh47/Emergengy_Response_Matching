package com.spe.request.models;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** A plain coordinate, e.g. a transport destination. */
public record Point(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                    @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}
