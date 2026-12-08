package com.spe.request.security;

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
 * Who may call what. Roles come from the token's "role" claim; whether the request is *yours*
 * (your request, your task, your resource) is checked in the services.
 */
@Configuration
public class SecurityConfig {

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
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.POST, "/requests", "/requests/*/cancel", "/requests/*/retry").hasRole(AuthUser.USER)
                        .requestMatchers(HttpMethod.POST, "/requests/*/checkout").hasAnyRole(AuthUser.USER, AuthUser.ORGANISATION)
                        .requestMatchers(HttpMethod.GET, "/requests").hasRole(AuthUser.USER)
                        .requestMatchers(HttpMethod.POST, "/requests/*/respond", "/requests/*/start", "/requests/*/deliver")
                                .hasRole(AuthUser.VOLUNTEER)
                        .requestMatchers(HttpMethod.GET, "/tasks", "/tasks/history").hasRole(AuthUser.VOLUNTEER)
                        .requestMatchers(HttpMethod.POST, "/requests/*/pickup", "/requests/*/checkin").hasRole(AuthUser.ORGANISATION)
                        .requestMatchers(HttpMethod.GET, "/handovers", "/handovers/history", "/handovers/guests").hasRole(AuthUser.ORGANISATION)
                        .anyRequest().authenticated()) // GET /requests/{id}: any party involved (checked in the service)
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(roleConverter()))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .addFilterAfter(new TokenVersionFilter(versions, errors), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** "role": "volunteer" → authority ROLE_volunteer. */
    private static JwtAuthenticationConverter roleConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(JwtConfig.ROLE);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
