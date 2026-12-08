package com.spe.resource.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Who may call what. Requests carry "Authorization: Bearer <JWT>"; there are no sessions or
 * cookies (so no CSRF). The token's "role" claim becomes ROLE_user / ROLE_volunteer /
 * ROLE_organisation, which the URL rules below check.
 */
@Configuration
public class SecurityConfig {

    public static final String USER = "user";
    public static final String VOLUNTEER = "volunteer";
    public static final String ORGANISATION = "organisation";

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, TokenVersions versions, JsonErrorWriter errors)
            throws Exception {
        AuthenticationEntryPoint unauthorized = (req, res, e) -> errors.write(res, 401,
                e instanceof InsufficientAuthenticationException ? "authentication required" : "invalid or expired token");
        AccessDeniedHandler forbidden = (req, res, e) -> errors.write(res, 403, "not allowed for your role");

        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login", "/auth/password/**").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.GET, "/catalogue/**").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/me/duty").hasRole(VOLUNTEER)
                        .requestMatchers("/resources/**").hasRole(ORGANISATION)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(roleConverter()))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .addFilterAfter(new TokenVersionFilter(versions, errors), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** "role": "organisation" → authority ROLE_organisation. */
    private static JwtAuthenticationConverter roleConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(JwtService.ROLE);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
