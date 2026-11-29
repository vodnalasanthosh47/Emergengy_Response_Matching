package com.spe.resource.models.profile;

import jakarta.validation.constraints.NotNull;

/** PUT /me/duty: false = off duty (no new matches), true = back on duty. */
public record DutyRequest(@NotNull Boolean onDuty) {}
