package com.spe.notification.exceptions;

import org.springframework.http.HttpStatus;

/**
 * An error that already knows its HTTP status. Services throw it; GlobalExceptionHandler turns it
 * into the standard error body (PublicError) with that status. The factory methods follow the error table (C10).
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String publicMessage;

    public ApiException(HttpStatus status, String message) {
        this(status, message, message);
    }

    /** detail goes to the logs only; publicMessage (null: a generic one) is what the client sees. */
    protected ApiException(HttpStatus status, String publicMessage, String detail) {
        super(detail);
        this.status = status;
        this.publicMessage = publicMessage;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getPublicMessage() {
        return publicMessage;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }

    public static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }

    public static ApiException tooManyRequests(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
    }

    public static ApiException unavailable(String message) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
