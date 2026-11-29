package com.spe.resource.security;

import com.spe.resource.config.AppProperties;
import com.spe.resource.exceptions.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Reset tokens (R10): proof that the caller entered the emailed code, good for setting a new
 * password once. {sub, tv, aud: "reset"}, with no role claim, so no service accepts one as a login
 * token. It carries the account's tokenVersion: the reset raises it, which makes the token useless
 * afterwards (single use).
 */
@Component
public class ResetTokens {

    public static final String AUDIENCE = "reset";

    /** Who the token is for, and the tokenVersion it was issued against. */
    public record Claims(String accountId, long tokenVersion) {}

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Clock clock;
    private final Duration ttl;

    public ResetTokens(JwtEncoder encoder, SecretKey jwtKey, Clock clock, AppProperties props) {
        this.encoder = encoder;
        this.clock = clock;
        this.ttl = props.passwordReset().tokenTtl();
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), jwt ->
                jwt.getAudience() != null && jwt.getAudience().contains(AUDIENCE) && jwt.getClaim(JwtService.TOKEN_VERSION) != null
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "not a reset token", null))));
        this.decoder = d;
    }

    public String issue(String accountId, long tokenVersion) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(accountId)
                .audience(List.of(AUDIENCE))
                .claim(JwtService.TOKEN_VERSION, tokenVersion)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    /** The token's claims; 400 if it is not a valid, unexpired reset token. */
    public Claims verify(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            return new Claims(jwt.getSubject(), ((Number) jwt.getClaim(JwtService.TOKEN_VERSION)).longValue());
        } catch (JwtException e) {
            throw ApiException.badRequest("reset link expired, start again");
        }
    }
}
