package com.spe.matching.exceptions;

/** A create found the key already taken by someone else's record. */
public class AlreadyExistsException extends RuntimeException {
    public AlreadyExistsException(String message) {
        super(message);
    }
}
