package com.spe.notification.exceptions;

import org.springframework.http.HttpStatus;

/** The record does not exist (or is deleted). */
public class NotFoundException extends ApiException {
    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
