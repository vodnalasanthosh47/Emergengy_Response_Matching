package com.spe.notification.exceptions;

import com.spe.notification.models.ErrorResponse;
import org.springframework.http.HttpStatus;

/**
 * The one place that decides what a client is told about an error. Every error body is
 * {"code": "CONFLICT", "error": "Email already registered."}: a stable code for programs and one
 * finished sentence for people. A server-side failure (5xx) never shows its cause (storage down,
 * a timeout, a bug); the caller logs that and the client gets a fixed, friendly message.
 */
public final class PublicError {

    private PublicError() {}

    public static ErrorResponse of(int status, String message) {
        HttpStatus resolved = HttpStatus.resolve(status);
        String code = resolved == null ? "ERROR" : resolved.name();
        boolean showMessage = status < 500 && message != null && !message.isBlank();
        return new ErrorResponse(code, showMessage ? sentence(message) : fallback(status));
    }

    /** What to say when there is nothing safe or specific to say. */
    static String fallback(int status) {
        return switch (status) {
            case 400 -> "That request isn't valid.";
            case 401 -> "Please log in to continue.";
            case 403 -> "You don't have permission to do that.";
            case 404 -> "We couldn't find what you were looking for.";
            case 405 -> "That action isn't supported.";
            case 409 -> "That changed in the meantime. Refresh and try again.";
            case 429 -> "Too many attempts. Wait a few minutes and try again.";
            case 502, 503, 504 -> "ReliefLink is temporarily unavailable. Please try again in a moment.";
            default -> status >= 500
                    ? "Something went wrong on our side. Please try again."
                    : "That request couldn't be completed.";
        };
    }

    /** "email already registered" becomes "Email already registered." */
    static String sentence(String message) {
        String s = message.strip();
        s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        char last = s.charAt(s.length() - 1);
        return last == '.' || last == '!' || last == '?' ? s : s + ".";
    }
}
