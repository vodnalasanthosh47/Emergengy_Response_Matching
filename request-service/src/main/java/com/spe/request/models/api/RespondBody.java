package com.spe.request.models.api;

import jakarta.validation.constraints.NotNull;

/** POST /requests/{id}/respond: the assigned volunteer's answer. */
public record RespondBody(@NotNull Action action) {

    public enum Action { ACCEPT, REJECT, ABANDON }
}
