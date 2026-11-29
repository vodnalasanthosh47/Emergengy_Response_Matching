package com.spe.request.models.api;

import com.spe.request.models.enums.RequestStatus;

/** The request's status after an action. */
public record StatusResponse(RequestStatus status) {}
