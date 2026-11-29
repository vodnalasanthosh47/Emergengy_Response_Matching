package com.spe.notification.security;

import com.spe.notification.config.AppProperties;
import com.spe.notification.exceptions.ApiException;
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
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Stream tickets (C5 issueStreamTicket): browsers cannot send an Authorization header when
 * opening an EventSource or a WebSocket, so the app first trades its login token for a ticket and
 * puts that in the URL. A ticket is {sub, role, tv, aud: "stream", scope}, lives STREAM_TICKET_TTL
 * (30 s), and opens only the one stream its scope names. It is checked when the stream opens.
 */
@Component
public class StreamTickets {

    public static final String SCOPE = "scope";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Clock clock;
    private final Duration ttl;

    public StreamTickets(JwtEncoder encoder, SecretKey jwtKey, Clock clock, AppProperties props) {
        this.encoder = encoder;
        this.clock = clock;
        this.ttl = props.jwt().ticketTtl();
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator expiry = new JwtTimestampValidator(Duration.ZERO); // a ticket lives 30 s: no leeway
        expiry.setClock(clock); // the same clock that stamped it
        d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(expiry, jwt ->
                jwt.getAudience() != null && jwt.getAudience().contains(JwtConfig.STREAM_AUDIENCE)
                        && jwt.getClaim(SCOPE) != null && jwt.getClaim(JwtConfig.ROLE) != null && jwt.getClaim(JwtConfig.TOKEN_VERSION) != null
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "not a stream ticket", null))));
        this.decoder = d;
    }

    public Duration ttl() {
        return ttl;
    }

    public String issue(AuthUser user, String scope) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.id())
                .audience(List.of(JwtConfig.STREAM_AUDIENCE))
                .claim(JwtConfig.ROLE, user.role())
                .claim(JwtConfig.TOKEN_VERSION, user.tokenVersion())
                .claim(SCOPE, scope)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    /** The ticket's holder, if it is a valid, unexpired ticket for exactly this scope; 401 otherwise. */
    public AuthUser verify(String ticket, String scope) {
        Jwt jwt;
        try {
            jwt = decoder.decode(ticket);
        } catch (JwtException e) {
            throw ApiException.unauthorized("invalid or expired ticket");
        }
        if (!scope.equals(jwt.getClaimAsString(SCOPE))) {
            throw ApiException.unauthorized("ticket is for another stream");
        }
        return AuthUser.from(jwt);
    }
}
