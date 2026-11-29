package com.spe.matching.exceptions;

/**
 * Storage cannot serve the call right now (shard failing over, Coordinator down). Transient: the
 * message is retried later without counting as an error.
 */
public class UnavailableException extends RuntimeException {
    public UnavailableException(String message) {
        super(message);
    }
}
