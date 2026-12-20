package com.cinema.gateway.infrastructure.filter;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationAndUserHeaderFilterTest {

    private final CorrelationAndUserHeaderFilter filter = new CorrelationAndUserHeaderFilter();

    @Test
    void generatesCorrelationIdAndStripsSpoofedUserIdWhenAnonymous() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/movies")
                .header(CorrelationAndUserHeaderFilter.USER_ID_HEADER, "spoofed-user")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return ex.getResponse().setComplete();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        String downstreamCorrelationId = forwarded.get().getRequest().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER);
        assertThat(downstreamCorrelationId).isNotBlank();
        assertThat(forwarded.get().getRequest().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.USER_ID_HEADER)).isNull();
        assertThat(exchange.getResponse().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER))
                .isEqualTo(downstreamCorrelationId);
    }

    @Test
    void preservesExistingCorrelationIdAndInjectsUserIdFromJwt() {
        Jwt jwt = new Jwt(
                "jwt-token",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of("sub", "real-user-123", "preferred_username", "user1")
        );
        JwtAuthenticationToken principal = new JwtAuthenticationToken(jwt, List.of(), "user1");

        MockServerHttpRequest request = MockServerHttpRequest.get("/api/bookings/me")
                .header(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, "corr-abc-123")
                .header(CorrelationAndUserHeaderFilter.USER_ID_HEADER, "spoofed-user")
                .build();
        MockServerWebExchange baseExchange = MockServerWebExchange.from(request);
        ServerWebExchange exchange = baseExchange.mutate().principal(Mono.just(principal)).build();

        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return ex.getResponse().setComplete();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(forwarded.get().getRequest().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER))
                .isEqualTo("corr-abc-123");
        assertThat(forwarded.get().getRequest().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.USER_ID_HEADER))
                .isEqualTo("real-user-123");
        assertThat(baseExchange.getResponse().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER))
                .isEqualTo("corr-abc-123");
    }
}
