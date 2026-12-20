package com.cinema.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class KeycloakReactiveJwtAuthenticationConverterTest {

    private final KeycloakReactiveJwtAuthenticationConverter converter =
            new KeycloakReactiveJwtAuthenticationConverter();

    @Test
    void extractsRealmRolesAndPreferredUsername() {
        Jwt jwt = new Jwt(
                "token",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "sub", "admin-id",
                        "preferred_username", "admin",
                        "realm_access", Map.of("roles", List.of("user", "ADMIN"))
                )
        );

        StepVerifier.create(converter.convert(jwt))
                .assertNext(auth -> {
                    assertThat(auth.getName()).isEqualTo("admin");
                    Set<String> authorities = auth.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .collect(Collectors.toSet());
                    assertThat(authorities).containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
                })
                .verifyComplete();
    }

    @Test
    void handlesMissingRealmAccessGracefully() {
        Jwt jwt = new Jwt(
                "token",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of("sub", "anon-sub")
        );

        StepVerifier.create(converter.convert(jwt))
                .assertNext(auth -> {
                    assertThat(auth.getName()).isEqualTo("anon-sub");
                    assertThat(auth.getAuthorities()).isEmpty();
                })
                .verifyComplete();
    }
}
