package com.cinema.gateway;

import com.cinema.gateway.infrastructure.filter.CorrelationAndUserHeaderFilter;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ConfigurationService;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end gateway routing, security, CORS, rate-limiting, OpenAPI rewrite, and circuit-breaker
 * fallback verification backed by an embedded WireMock server.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = {ApiGatewayApplication.class, ApiGatewayRoutingIT.TestGatewayConfig.class}
)
@ActiveProfiles("test")
class ApiGatewayRoutingIT {

    private static WireMockServer wireMock;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private StubRateLimiter stubRateLimiter;

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stopWireMock() {
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        String baseUrl = "http://localhost:" + wireMock.port();
        registry.add("MOVIE_URL", () -> baseUrl);
        registry.add("CINEMA_URL", () -> baseUrl);
        registry.add("BOOKING_URL", () -> baseUrl);
        registry.add("PAYMENT_URL", () -> baseUrl);
        registry.add("NOTIFICATION_URL", () -> baseUrl);
        registry.add("CORS_ALLOWED_ORIGINS", () -> "http://localhost:3000,http://localhost:5173");
    }

    @BeforeEach
    void resetState() {
        wireMock.resetAll();
        stubRateLimiter.setAllowed(true);
    }

    @Test
    void publicMovieRoutePassesWithoutTokenAndEchoesCorrelationId() {
        wireMock.stubFor(get(urlEqualTo("/api/movies"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"content\":[]}")));

        webTestClient.get()
                .uri("/api/movies")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER)
                .expectBody().json("{\"content\":[]}");

        wireMock.verify(getRequestedFor(urlEqualTo("/api/movies"))
                .withHeader(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, matching(".+")));
    }

    @Test
    void publicSeatAvailabilityRoutePassesWithoutToken() {
        wireMock.stubFor(get(urlEqualTo("/api/bookings/showtimes/42/seats"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"seats\":[]}")));

        webTestClient.get()
                .uri("/api/bookings/showtimes/42/seats")
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("{\"seats\":[]}");
    }

    @Test
    void protectedRouteReturns401ProblemDetailWithoutToken() {
        webTestClient.get()
                .uri("/api/bookings/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().exists(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER)
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.code").isEqualTo("UNAUTHORIZED");
    }

    @Test
    void protectedRouteWithValidTokenRelaysAuthorizationAndSetsUserId() {
        wireMock.stubFor(get(urlEqualTo("/api/bookings/me"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("[]")));

        webTestClient.get()
                .uri("/api/bookings/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                .header(CorrelationAndUserHeaderFilter.USER_ID_HEADER, "spoofed-user")
                .header(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, "req-corr-999")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, "req-corr-999")
                .expectBody().json("[]");

        wireMock.verify(getRequestedFor(urlEqualTo("/api/bookings/me"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer valid-token"))
                .withHeader(CorrelationAndUserHeaderFilter.USER_ID_HEADER, equalTo("user-123"))
                .withHeader(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, equalTo("req-corr-999")));
    }

    @Test
    void corsPreflightAllowsConfiguredOrigin() {
        webTestClient.options()
                .uri("/api/bookings")
                .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Idempotency-Key")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000")
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS,
                        value -> assertThat(value).contains("POST"));
    }

    @Test
    void downstream503TriggersCircuitBreakerFallbackWithRfc7807() {
        wireMock.stubFor(get(urlEqualTo("/api/movies/999"))
                .willReturn(aResponse().withStatus(503)));

        webTestClient.get()
                .uri("/api/movies/999")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE")
                .jsonPath("$.service").isEqualTo("movie-service");
    }

    @Test
    void openApiAggregationRouteRewritesToServiceDocs() {
        wireMock.stubFor(get(urlEqualTo("/v3/api-docs"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"openapi\":\"3.0.1\"}")));

        webTestClient.get()
                .uri("/v3/api-docs/movie-service")
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("{\"openapi\":\"3.0.1\"}");
    }

    @Test
    void returns429WhenRateLimitExceeded() {
        stubRateLimiter.setAllowed(false);

        webTestClient.get()
                .uri("/api/movies")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @TestConfiguration
    static class TestGatewayConfig {

        @Bean
        @Primary
        ReactiveJwtDecoder testReactiveJwtDecoder() {
            return token -> {
                if ("valid-token".equals(token)) {
                    Jwt jwt = new Jwt(
                            token,
                            Instant.now(),
                            Instant.now().plusSeconds(300),
                            Map.of("alg", "RS256"),
                            Map.of(
                                    "sub", "user-123",
                                    "preferred_username", "user1",
                                    "email", "user1@cinema.local",
                                    "realm_access", Map.of("roles", List.of("USER"))
                            )
                    );
                    return Mono.just(jwt);
                }
                return Mono.error(new BadJwtException("Invalid test token"));
            };
        }

        @Bean
        @Primary
        StubRateLimiter testRateLimiter() {
            return new StubRateLimiter();
        }
    }

    /**
     * In-memory {@link RedisRateLimiter} stub so gateway route tests verify rate-limit wiring
     * without requiring a live Redis container.
     */
    static class StubRateLimiter extends RedisRateLimiter {

        private final AtomicBoolean allowed = new AtomicBoolean(true);

        StubRateLimiter() {
            super(20, 40);
        }

        void setAllowed(boolean value) {
            this.allowed.set(value);
        }

        @Override
        public void setApplicationContext(ApplicationContext context) throws BeansException {
            if (context.getBeanNamesForType(ConfigurationService.class).length > 0) {
                setConfigurationService(context.getBean(ConfigurationService.class));
            }
        }

        @Override
        public Mono<Response> isAllowed(String routeId, String id) {
            boolean ok = allowed.get();
            return Mono.just(new Response(ok, Map.of("X-RateLimit-Remaining", ok ? "19" : "0")));
        }
    }
}
