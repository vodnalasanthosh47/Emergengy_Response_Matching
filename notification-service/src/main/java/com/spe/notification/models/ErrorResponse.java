package com.spe.notification.models;

/**
 * The body of every error response: {"code": "SERVICE_UNAVAILABLE", "error": "..."}. Built only
 * by PublicError, so what a client sees is always safe to show to a person.
 */
public record ErrorResponse(String code, String error) {}
