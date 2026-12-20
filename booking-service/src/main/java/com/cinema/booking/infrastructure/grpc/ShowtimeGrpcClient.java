package com.cinema.booking.infrastructure.grpc;

import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.common.web.ApiException;
import com.cinema.grpc.showtime.v1.GetShowtimeRequest;
import com.cinema.grpc.showtime.v1.SeatInfo;
import com.cinema.grpc.showtime.v1.ShowtimeGrpcServiceGrpc;
import com.cinema.grpc.showtime.v1.ShowtimeReply;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * gRPC client for {@code ShowtimeGrpcService.GetShowtime} with:
 * <ul>
 *   <li>2s per-call deadline</li>
 *   <li>Resilience4j CircuitBreaker + Retry</li>
 *   <li>Short-lived Caffeine cache (~30s) plus a longer-lived last-known cache served as fallback
 *       when the circuit is open or cinema-service is temporarily unreachable</li>
 *   <li>{@code Status.NOT_FOUND} mapped directly to HTTP 404 without tripping the circuit breaker</li>
 * </ul>
 */
@Component
public class ShowtimeGrpcClient implements ShowtimeClient {

    private static final Logger log = LoggerFactory.getLogger(ShowtimeGrpcClient.class);
    private static final String RESILIENCE_INSTANCE = "cinemaGrpc";

    @GrpcClient("cinema-service")
    private ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceBlockingStub showtimeStub;

    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final long deadlineMs;
    private final Cache<Long, ShowtimeLayout> freshCache;
    private final Cache<Long, ShowtimeLayout> lastKnownCache;

    public ShowtimeGrpcClient(
            CircuitBreakerRegistry circuitBreakerRegistry,
            RetryRegistry retryRegistry,
            BookingProperties properties) {
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(RESILIENCE_INSTANCE);
        this.retry = retryRegistry.retry(RESILIENCE_INSTANCE);
        this.deadlineMs = properties.grpcDeadlineMs();
        this.freshCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(properties.showtimeCacheTtlSeconds()))
                .maximumSize(1000)
                .build();
        this.lastKnownCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofHours(1))
                .maximumSize(2000)
                .build();
    }

    /** Visible for unit tests that inject a mocked gRPC stub directly. */
    void setShowtimeStub(ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceBlockingStub showtimeStub) {
        this.showtimeStub = showtimeStub;
    }

    @Override
    public ShowtimeLayout getShowtime(long showtimeId) {
        ShowtimeLayout cached = freshCache.getIfPresent(showtimeId);
        if (cached != null) {
            return cached;
        }

        Supplier<ShowtimeLayout> remoteCall = () -> fetchRemote(showtimeId);
        Supplier<ShowtimeLayout> decorated = CircuitBreaker.decorateSupplier(
                circuitBreaker,
                Retry.decorateSupplier(retry, remoteCall));

        try {
            ShowtimeLayout layout = decorated.get();
            freshCache.put(showtimeId, layout);
            lastKnownCache.put(showtimeId, layout);
            return layout;
        } catch (ApiException apiException) {
            throw apiException;
        } catch (RuntimeException ex) {
            ShowtimeLayout fallback = lastKnownCache.getIfPresent(showtimeId);
            if (fallback != null) {
                log.warn("Cinema gRPC unavailable for showtime {} ({}); serving last-known cached layout",
                        showtimeId, ex.getMessage());
                return fallback;
            }
            log.error("Cinema gRPC unavailable for showtime {} with no cached fallback", showtimeId, ex);
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "CINEMA_SERVICE_UNAVAILABLE",
                    "Cinema service is temporarily unavailable");
        }
    }

    /** Clears the short-lived fresh cache while keeping last-known fallback intact (useful for tests). */
    public void invalidateFreshCache(long showtimeId) {
        freshCache.invalidate(showtimeId);
    }

    private ShowtimeLayout fetchRemote(long showtimeId) {
        try {
            GetShowtimeRequest request = GetShowtimeRequest.newBuilder()
                    .setShowtimeId(showtimeId)
                    .build();
            ShowtimeReply reply = showtimeStub
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                    .getShowtime(request);
            return toLayout(reply);
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw ApiException.notFound("Showtime", showtimeId);
            }
            throw e;
        }
    }

    static ShowtimeLayout toLayout(ShowtimeReply reply) {
        List<ShowtimeLayout.SeatLayout> seats = reply.getSeatsList().stream()
                .map(ShowtimeGrpcClient::toSeat)
                .toList();
        return new ShowtimeLayout(
                reply.getId(),
                reply.getMovieId(),
                reply.getMovieTitle(),
                reply.getPosterUrl(),
                reply.getCinemaId(),
                reply.getCinemaName(),
                reply.getHallId(),
                reply.getHallName(),
                Instant.parse(reply.getStartTime()),
                Instant.parse(reply.getEndTime()),
                new BigDecimal(reply.getBasePrice()),
                reply.getHot(),
                seats);
    }

    private static ShowtimeLayout.SeatLayout toSeat(SeatInfo info) {
        return new ShowtimeLayout.SeatLayout(
                info.getCode(),
                info.getRow(),
                info.getNumber(),
                info.getType(),
                new BigDecimal(info.getPrice()));
    }
}
