package com.cinema.gateway.api;

import com.cinema.gateway.infrastructure.filter.CorrelationAndUserHeaderFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashSet;

/**
 * Resilience4j circuit breaker fallback returning RFC 7807 {@code 503 Service Unavailable} responses
 * when a downstream microservice is unreachable, timing out, or failing.
 */
@RestController
@RequestMapping("/fallback")
public class FallbackController {

    private static final Logger log = LoggerFactory.getLogger(FallbackController.class);

    @RequestMapping("/{service}")
    public Mono<ResponseEntity<ProblemDetail>> fallback(
            @PathVariable String service,
            ServerWebExchange exchange
    ) {
        String correlationId = exchange.getRequest().getHeaders()
                .getFirst(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER);
        URI originalUri = resolveOriginalUri(exchange);

        Throwable cause = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);
        if (cause != null) {
            log.warn("Circuit breaker fallback triggered for service={} path={} correlationId={} cause={}",
                    service, originalUri, correlationId, cause.toString());
        } else {
            log.warn("Circuit breaker fallback triggered for service={} path={} correlationId={}",
                    service, originalUri, correlationId);
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Service '" + service + "' is temporarily unavailable. Please try again shortly."
        );
        problem.setTitle(HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase());
        problem.setInstance(originalUri);
        problem.setProperty("code", "SERVICE_UNAVAILABLE");
        problem.setProperty("service", service);
        problem.setProperty("timestamp", Instant.now());
        if (correlationId != null && !correlationId.isBlank()) {
            problem.setProperty("correlationId", correlationId);
        }

        ResponseEntity.BodyBuilder builder = ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (correlationId != null && !correlationId.isBlank()) {
            builder.header(CorrelationAndUserHeaderFilter.CORRELATION_ID_HEADER, correlationId);
        }

        return Mono.just(builder.body(problem));
    }

    private URI resolveOriginalUri(ServerWebExchange exchange) {
        Object attr = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (attr instanceof LinkedHashSet<?> uris && !uris.isEmpty()) {
            Object first = uris.iterator().next();
            if (first instanceof URI uri && uri.getPath() != null) {
                return URI.create(uri.getPath());
            }
        }
        return URI.create(exchange.getRequest().getPath().value());
    }
}
