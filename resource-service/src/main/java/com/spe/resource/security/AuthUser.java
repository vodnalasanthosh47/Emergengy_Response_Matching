package com.spe.resource.security;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The caller, taken from their verified token. Controllers get it with
 * {@code @AuthenticationPrincipal Jwt jwt} and {@code AuthUser.from(jwt)}.
 */
public record AuthUser(String id, String role, long tokenVersion) {

    public static AuthUser from(Jwt jwt) {
        Object tv = jwt.getClaim(JwtService.TOKEN_VERSION);
        return new AuthUser(jwt.getSubject(), jwt.getClaimAsString(JwtService.ROLE), ((Number) tv).longValue());
    }
}
