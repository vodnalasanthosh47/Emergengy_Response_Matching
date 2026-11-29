package com.spe.request.security;

import com.spe.request.config.AppProperties;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Checks login tokens issued by the Resource Service (HS256, shared JWT_SECRET). This service never
 * issues tokens.
 */
@Configuration
public class JwtConfig {

    public static final String ROLE = "role";
    public static final String TOKEN_VERSION = "tv";
    /** The audience stream tickets carry (issued by the Notification Service). */
    public static final String STREAM_AUDIENCE = "stream";

    @Bean
    public SecretKey jwtKey(AppProperties props) {
        return new SecretKeySpec(props.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** Checks signature and expiry, then that this is a login token with the claims we need. */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), loginTokensOnly()));
        return decoder;
    }

    /** A stream ticket opens one SSE/WebSocket stream and nothing else (C5 requireAuth). */
    static OAuth2TokenValidator<Jwt> loginTokensOnly() {
        return jwt -> {
            if (jwt.getAudience() != null && jwt.getAudience().contains(STREAM_AUDIENCE)) {
                return invalid("stream tickets cannot be used here");
            }
            if (jwt.getSubject() == null || jwt.getClaim(ROLE) == null || jwt.getClaim(TOKEN_VERSION) == null) {
                return invalid("token is missing claims");
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    private static OAuth2TokenValidatorResult invalid(String message) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", message, null));
    }
}
