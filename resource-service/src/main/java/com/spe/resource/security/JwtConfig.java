package com.spe.resource.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.spe.resource.config.AppProperties;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Passwords (bcrypt) and login tokens (JWT, HS256 with the shared JWT_SECRET, so every service
 * can check a token without calling this one).
 */
@Configuration
public class JwtConfig {

    /** The audience stream tickets carry (issued by the Notification Service). */
    public static final String STREAM_AUDIENCE = "stream";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecretKey jwtKey(AppProperties props) {
        return new SecretKeySpec(props.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    /** Checks signature and expiry, then that this is a login token with the claims we need. */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), loginTokensOnly()));
        return decoder;
    }

    /**
     * A stream ticket opens one SSE/WebSocket stream and nothing else (C5 requireAuth); a reset
     * token sets one new password and nothing else (R10).
     */
    static OAuth2TokenValidator<Jwt> loginTokensOnly() {
        return jwt -> {
            if (jwt.getAudience() != null && jwt.getAudience().contains(STREAM_AUDIENCE)) {
                return invalid("stream tickets cannot be used here");
            }
            if (jwt.getAudience() != null && jwt.getAudience().contains(ResetTokens.AUDIENCE)) {
                return invalid("reset tokens cannot be used here");
            }
            if (jwt.getSubject() == null || jwt.getClaim(JwtService.ROLE) == null || jwt.getClaim(JwtService.TOKEN_VERSION) == null) {
                return invalid("token is missing claims");
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    private static OAuth2TokenValidatorResult invalid(String message) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", message, null));
    }
}
