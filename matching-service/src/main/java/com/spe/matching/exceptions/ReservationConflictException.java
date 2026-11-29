package com.spe.matching.exceptions;

/**
 * A reservation could not be made: someone else took the stock or capacity first, or the record
 * is no longer available (C8 "Abort(409)"). The match attempt fails and is compensated.
 */
public class ReservationConflictException extends RuntimeException {
    public ReservationConflictException(String message) {
        super(message);
    }
}
