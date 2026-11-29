package com.spe.notification.exceptions;

import org.springframework.http.HttpStatus;

/** Storage cannot serve the call right now (shard failing over, Coordinator down). Retry later. */
public class UnavailableException extends ApiException {
    public UnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
