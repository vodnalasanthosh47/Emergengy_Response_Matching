package com.spe.resource.security;

import com.spe.resource.config.AppProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Issues login tokens (C5 issueToken): {sub, role, tv, iat, exp}. */
@Service
public class JwtService {

    public static final String ROLE = "role";
    public static final String TOKEN_VERSION = "tv";

    private final JwtEncoder encoder;
    private final Clock clock;
    private final Duration ttl;

    public JwtService(JwtEncoder encoder, Clock clock, AppProperties props) {
        this.encoder = encoder;
        this.clock = clock;
        this.ttl = props.jwt().tokenTtl();
    }

    /** A token for this account, valid for TOKEN_TTL or until its tokenVersion is raised. */
    public String issue(String accountId, String role, long tokenVersion) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(accountId)
                .claim(ROLE, role)
                .claim(TOKEN_VERSION, tokenVersion)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
