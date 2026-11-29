package com.spe.resource.models.auth;

/** The account's ID and a login token. */
public record AuthResponse(String id, String token) {}
