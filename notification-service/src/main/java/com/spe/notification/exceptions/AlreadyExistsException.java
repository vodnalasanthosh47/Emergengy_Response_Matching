package com.spe.notification.exceptions;

import org.springframework.http.HttpStatus;

/** A create found the key already taken by someone else's record. */
public class AlreadyExistsException extends ApiException {
    public AlreadyExistsException(String message) {
        super(HttpStatus.CONFLICT, message);
    }

    /** A storage key that is already taken: the key is logged, never shown. */
    public static AlreadyExistsException key(String key) {
        return new AlreadyExistsException(key, true);
    }

    private AlreadyExistsException(String key, boolean internal) {
        super(HttpStatus.CONFLICT, null, "already exists: " + key);
    }
}
