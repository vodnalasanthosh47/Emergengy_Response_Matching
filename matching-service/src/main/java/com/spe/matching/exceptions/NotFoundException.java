package com.spe.matching.exceptions;

/** The record does not exist (or is deleted). */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
