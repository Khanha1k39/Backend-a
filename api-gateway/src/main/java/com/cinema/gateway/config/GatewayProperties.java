package com.cinema.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

/**
 * Gateway-specific security and CORS settings bound from environment variables.
 */
@ConfigurationProperties(prefix = "app.gateway")
public record GatewayProperties(
        String issuer,
        String jwkSetUri,
        String corsAllowedOrigins
) {
    public GatewayProperties {
        if (issuer == null || issuer.isBlank()) {
            issuer = "http://localhost:8180/realms/cinema";
        }
        if (jwkSetUri == null || jwkSetUri.isBlank()) {
            jwkSetUri = "http://localhost:8180/realms/cinema/protocol/openid-connect/certs";
        }
        if (corsAllowedOrigins == null || corsAllowedOrigins.isBlank()) {
            corsAllowedOrigins = "http://localhost:3000";
        }
    }

    public List<String> allowedOriginList() {
        return Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
