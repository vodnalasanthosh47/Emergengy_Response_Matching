package com.spe.request.models;

/** The body of every error response: {"error": "..."}. */
public record ErrorResponse(String error) {}
