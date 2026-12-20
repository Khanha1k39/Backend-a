package com.cinema.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Security settings shared by all servlet services.
 *
 * @param issuer      expected {@code iss} claim (Keycloak realm URL as seen by the browser)
 * @param jwkSetUri   JWKS URL reachable from inside the cluster
 * @param publicPaths Ant patterns permitted without token. Prefix with {@code GET:} / {@code POST:} to restrict the method.
 */
@ConfigurationProperties(prefix = "app.security")
public record CinemaSecurityProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("http://localhost:8180/realms/cinema") String issuer,
        @DefaultValue("http://localhost:8180/realms/cinema/protocol/openid-connect/certs") String jwkSetUri,
        @DefaultValue({"/actuator/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/error"})
        List<String> defaultPublicPaths,
        @DefaultValue({}) List<String> publicPaths) {
}
