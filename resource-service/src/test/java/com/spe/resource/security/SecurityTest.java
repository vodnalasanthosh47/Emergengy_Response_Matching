package com.spe.resource.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.exceptions.UnavailableException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
@Import(SecurityTest.ProbeController.class)
class SecurityTest {

    @RestController
    static class ProbeController {
        @GetMapping("/test/whoami")
        AuthUser whoami(@AuthenticationPrincipal Jwt jwt) {
            return AuthUser.from(jwt);
        }

        @GetMapping("/resources/__probe")
        String orgOnly() {
            return "ok";
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService tokens;
    @Autowired JwtEncoder encoder;
    @Autowired PasswordEncoder passwords;
    @MockitoBean TokenVersions versions; // returns 0 unless told otherwise: every token is current

    static final String ORG = "organisation:tdr1w:o1";

    ResultActions getWith(String path, String token) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer " + token));
    }

    /** A token with any claims we like, signed with the real key (or another one). */
    String custom(JwtClaimsSet claims, JwtEncoder with) {
        return with.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    @Test
    void validTokenIdentifiesTheCaller() throws Exception {
        getWith("/test/whoami", tokens.issue(ORG, "organisation", 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORG))
                .andExpect(jsonPath("$.role").value("organisation"))
                .andExpect(jsonPath("$.tokenVersion").value(3));
    }

    @Test
    void missingOrBadTokenIs401Json() throws Exception {
        mvc.perform(get("/test/whoami"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Authentication required."))
                .andExpect(header().exists("X-Request-Id"));
        getWith("/test/whoami", "not.a.jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid or expired token."));
    }

    @Test
    void expiredForgedAndStreamTokensAreRejected() throws Exception {
        Instant past = Instant.now().minusSeconds(3600);
        String expired = custom(JwtClaimsSet.builder().subject(ORG).claim("role", "organisation").claim("tv", 1)
                .issuedAt(past.minusSeconds(60)).expiresAt(past).build(), encoder);
        getWith("/test/whoami", expired).andExpect(status().isUnauthorized());

        JwtEncoder otherKey = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(
                "some-other-secret-that-is-32-bytes!!".getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
        String forged = custom(JwtClaimsSet.builder().subject(ORG).claim("role", "organisation").claim("tv", 1)
                .expiresAt(Instant.now().plusSeconds(600)).build(), otherKey);
        getWith("/test/whoami", forged).andExpect(status().isUnauthorized());

        String streamTicket = custom(JwtClaimsSet.builder().subject(ORG).claim("role", "organisation").claim("tv", 1)
                .audience(List.of("stream")).claim("scope", "events").expiresAt(Instant.now().plusSeconds(30)).build(), encoder);
        getWith("/test/whoami", streamTicket).andExpect(status().isUnauthorized());

        String noRole = custom(JwtClaimsSet.builder().subject(ORG).claim("tv", 1)
                .expiresAt(Instant.now().plusSeconds(600)).build(), encoder);
        getWith("/test/whoami", noRole).andExpect(status().isUnauthorized());
    }

    @Test
    void organisationOnlyRoutes() throws Exception {
        getWith("/resources/__probe", tokens.issue("volunteer:ab12cd34:v1", "volunteer", 1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Not allowed for your role."));
        getWith("/resources/__probe", tokens.issue(ORG, "organisation", 1)).andExpect(status().isOk());
    }

    /** After a password change the stored tokenVersion is 2: tokens with tv 1 stop working. */
    @Test
    void revokedTokenIs401() throws Exception {
        when(versions.current(ORG)).thenReturn(2L);
        getWith("/test/whoami", tokens.issue(ORG, "organisation", 1))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token revoked."));
        getWith("/test/whoami", tokens.issue(ORG, "organisation", 2)).andExpect(status().isOk());
    }

    @Test
    void deletedAccountOrStorageDown() throws Exception {
        doThrow(new NotFoundException("gone")).when(versions).current(anyString());
        getWith("/test/whoami", tokens.issue(ORG, "organisation", 1))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Account no longer exists."));

        // doThrow, not when(): when() would call the mock, which already throws
        doThrow(new UnavailableException("storage unavailable")).when(versions).current(anyString());
        getWith("/test/whoami", tokens.issue(ORG, "organisation", 1)).andExpect(status().isServiceUnavailable());
    }

    @Test
    void publicRoutesNeedNoToken() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void passwordsAreBcryptHashed() {
        String hash = passwords.encode("correct horse");
        assertThat(hash).startsWith("$2").doesNotContain("correct horse");
        assertThat(passwords.matches("correct horse", hash)).isTrue();
        assertThat(passwords.matches("wrong", hash)).isFalse();
    }
}
