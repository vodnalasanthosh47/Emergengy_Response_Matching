package com.spe.notification.security;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.exceptions.NotFoundException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs right after the token is verified: rejects tokens issued before the account's last
 * password change (their tv is lower than the stored tokenVersion), and tokens of deleted accounts.
 * Not a @Component on purpose: SecurityConfig adds it to the security chain only.
 */
public class TokenVersionFilter extends OncePerRequestFilter {

    private final TokenVersions versions;
    private final JsonErrorWriter errors;

    public TokenVersionFilter(TokenVersions versions, JsonErrorWriter errors) {
        this.versions = versions;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token) {
            AuthUser user = AuthUser.from(token.getToken());
            try {
                if (user.tokenVersion() < versions.current(user.id())) {
                    errors.write(response, 401, "token revoked");
                    return;
                }
            } catch (NotFoundException e) {
                errors.write(response, 401, "account no longer exists");
                return;
            } catch (ApiException e) {
                errors.write(response, e.getStatus().value(), e.getMessage()); // e.g. 503: storage down
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
