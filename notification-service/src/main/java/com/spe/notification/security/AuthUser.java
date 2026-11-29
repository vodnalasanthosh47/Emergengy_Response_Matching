package com.spe.notification.security;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The caller, taken from their verified token. Controllers get it with
 * {@code @AuthenticationPrincipal Jwt jwt} and {@code AuthUser.from(jwt)}.
 */
public record AuthUser(String id, String role, long tokenVersion) {

    public static final String USER = "user";
    public static final String VOLUNTEER = "volunteer";
    public static final String ORGANISATION = "organisation";

    public static AuthUser from(Jwt jwt) {
        Object tv = jwt.getClaim(JwtConfig.TOKEN_VERSION);
        return new AuthUser(jwt.getSubject(), jwt.getClaimAsString(JwtConfig.ROLE), ((Number) tv).longValue());
    }
}
