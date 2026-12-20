package com.cinema.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

class RateLimiterKeyResolverTest {

    private final KeyResolver resolver = new RateLimiterConfig().userOrIpKeyResolver();

    @Test
    void resolvesJwtSubjectWhenAuthenticated() {
        Jwt jwt = new Jwt(
                "token-value",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of("sub", "user-uuid-42", "preferred_username", "user1")
        );
        Principal principal = new JwtAuthenticationToken(jwt, List.of(), "user1");
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/bookings/me").build())
                .mutate()
                .principal(Mono.just(principal))
                .build();

        StepVerifier.create(resolver.resolve(exchange))
                .expectNext("user:user-uuid-42")
                .verifyComplete();
    }

    @Test
    void resolvesFirstForwardedIpWhenAnonymous() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/movies")
                .header("X-Forwarded-For", "203.0.113.10, 10.0.0.1")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 5555))
                .build();
        ServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(resolver.resolve(exchange))
                .expectNext("ip:203.0.113.10")
                .verifyComplete();
    }

    @Test
    void fallsBackToRemoteAddressWhenNoForwardedHeader() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/movies")
                .remoteAddress(new InetSocketAddress("192.168.1.50", 54321))
                .build();
        ServerWebExchange exchange = MockServerWebExchange.from(request);

        StepVerifier.create(resolver.resolve(exchange))
                .expectNext("ip:192.168.1.50")
                .verifyComplete();
    }

    @Test
    void fallsBackToUnknownWhenNoIpAvailable() {
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/movies").build());

        StepVerifier.create(resolver.resolve(exchange))
                .expectNext("ip:unknown")
                .verifyComplete();
    }
}
