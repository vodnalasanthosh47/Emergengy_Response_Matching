package com.spe.notification.exceptions;

import org.springframework.http.HttpStatus;

/** The record does not exist (or is deleted). */
public class NotFoundException extends ApiException {
    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }

    /** A storage key that has no record: the key is logged, never shown. */
    public static NotFoundException key(String key) {
        return new NotFoundException(key, true);
    }

    private NotFoundException(String key, boolean internal) {
        super(HttpStatus.NOT_FOUND, null, "not found: " + key);
    }
}
