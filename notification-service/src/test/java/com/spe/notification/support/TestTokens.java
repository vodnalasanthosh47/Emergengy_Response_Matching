package com.spe.notification.support;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Login tokens as the Resource Service would issue them (same default dev secret). */
public final class TestTokens {

    private static final JwtEncoder ENCODER = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(
            "dev-secret-change-me-dev-secret-change-me".getBytes(StandardCharsets.UTF_8), "HmacSHA256")));

    private TestTokens() {}

    public static String bearer(String accountId, String role) {
        return bearer(accountId, role, 1);
    }

    /** A login token issued at tokenVersion {@code tv}. */
    public static String bearer(String accountId, String role, long tv) {
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(accountId).claim("role", role).claim("tv", tv)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).build();
        return "Bearer " + ENCODER.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
