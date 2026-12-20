package com.cinema.gateway.infrastructure.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.UUID;

/**
 * Global gateway filter that:
 * <ul>
 *   <li>Generates or propagates {@code X-Correlation-Id} to downstream services and echoes it in the response.</li>
 *   <li>Strips any client-supplied {@code X-User-Id} header (preventing spoofing) and sets {@code X-User-Id}
 *       from the verified JWT {@code sub} claim when the request is authenticated.</li>
 * </ul>
 */
@Component
public class CorrelationAndUserHeaderFilter implements GlobalFilter, Ordered {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String USER_ID_HEADER = "X-User-Id";

    private static final Logger log = LoggerFactory.getLogger(CorrelationAndUserHeaderFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String existing = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
        String correlationId = (existing == null || existing.isBlank())
                ? UUID.randomUUID().toString()
                : existing.trim();

        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, correlationId);
            return Mono.empty();
        });

        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .map(jwtAuth -> Optional.ofNullable(jwtAuth.getToken().getSubject()).filter(s -> !s.isBlank()))
                .defaultIfEmpty(Optional.empty())
                .flatMap(userIdOpt -> {
                    ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
                            .headers(headers -> {
                                headers.set(CORRELATION_ID_HEADER, correlationId);
                                headers.remove(USER_ID_HEADER);
                                userIdOpt.ifPresent(sub -> headers.set(USER_ID_HEADER, sub));
                            })
                            .build();

                    if (log.isDebugEnabled()) {
                        log.debug("Forwarding {} {} [correlationId={}, userId={}]",
                                mutatedRequest.getMethod(),
                                mutatedRequest.getPath().value(),
                                correlationId,
                                userIdOpt.orElse("anonymous"));
                    }

                    return chain.filter(exchange.mutate().request(mutatedRequest).build());
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
