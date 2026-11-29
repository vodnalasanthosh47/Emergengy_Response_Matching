package com.spe.resource.exceptions;

import org.springframework.http.HttpStatus;

/** A create found the key already taken by someone else's record. */
public class AlreadyExistsException extends ApiException {
    public AlreadyExistsException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
