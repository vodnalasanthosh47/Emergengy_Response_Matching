package com.spe.notification.models.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /events/ticket: "events", "gps" or "tracking:{request_id}". */
public record TicketRequest(@NotBlank @Size(max = 200) String scope) {}
