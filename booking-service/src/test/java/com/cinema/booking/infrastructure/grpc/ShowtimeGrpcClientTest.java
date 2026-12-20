package com.cinema.booking.infrastructure.grpc;

import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.common.web.ApiException;
import com.cinema.grpc.showtime.v1.GetShowtimeRequest;
import com.cinema.grpc.showtime.v1.SeatInfo;
import com.cinema.grpc.showtime.v1.ShowtimeGrpcServiceGrpc;
import com.cinema.grpc.showtime.v1.ShowtimeReply;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShowtimeGrpcClientTest {

    @Mock
    private ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceBlockingStub stub;

    private CircuitBreakerRegistry cbRegistry;
    private ShowtimeGrpcClient client;

    @BeforeEach
    void setUp() {
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50)
                .ignoreExceptions(ApiException.class)
                .build();
        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(10))
                .ignoreExceptions(ApiException.class)
                .build();

        cbRegistry = CircuitBreakerRegistry.of(cbConfig);
        RetryRegistry retryRegistry = RetryRegistry.of(retryConfig);
        BookingProperties props = new BookingProperties(600, 8, 20, 600, 24, 5000, 1000, 30, 2000, "VND");

        client = new ShowtimeGrpcClient(cbRegistry, retryRegistry, props);
        client.setShowtimeStub(stub);
    }

    private ShowtimeReply reply(long id) {
        return ShowtimeReply.newBuilder()
                .setId(id)
                .setMovieId(1L)
                .setMovieTitle("Oppenheimer")
                .setPosterUrl("https://picsum.photos/seed/movie1/400/600")
                .setCinemaId(1L)
                .setCinemaName("CGV Ha Noi")
                .setHallId(2L)
                .setHallName("IMAX 1")
                .setStartTime("2026-12-20T12:00:00Z")
                .setEndTime("2026-12-20T15:00:00Z")
                .setBasePrice("120000")
                .setHot(false)
                .addSeats(SeatInfo.newBuilder()
                        .setCode("A1").setRow("A").setNumber(1).setType("STANDARD").setPrice("120000").build())
                .build();
    }

    @Test
    void mapsNotFoundTo404WithoutTrippingCircuitOrRetrying() {
        when(stub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(stub);
        when(stub.getShowtime(any(GetShowtimeRequest.class)))
                .thenThrow(new StatusRuntimeException(Status.NOT_FOUND));

        assertThatThrownBy(() -> client.getShowtime(999L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        verify(stub, times(1)).getShowtime(any());
        CircuitBreaker cb = cbRegistry.circuitBreaker("cinemaGrpc");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(cb.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void cachesLayoutAndServesLastKnownFallbackWhenCircuitIsOpen() {
        when(stub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(stub);
        when(stub.getShowtime(any(GetShowtimeRequest.class))).thenReturn(reply(7L));

        // 1st call populates fresh + lastKnown cache
        ShowtimeLayout first = client.getShowtime(7L);
        assertThat(first.movieTitle()).isEqualTo("Oppenheimer");

        // 2nd call hits fresh cache (no extra RPC)
        ShowtimeLayout second = client.getShowtime(7L);
        assertThat(second).isEqualTo(first);
        verify(stub, times(1)).getShowtime(any());

        // Expire fresh cache and force circuit breaker OPEN -> serves lastKnown fallback
        client.invalidateFreshCache(7L);
        cbRegistry.circuitBreaker("cinemaGrpc").transitionToOpenState();

        ShowtimeLayout fallback = client.getShowtime(7L);
        assertThat(fallback).isEqualTo(first);
        verify(stub, times(1)).getShowtime(any());
    }

    @Test
    void throws503WhenUnavailableAndNoCachedFallback() {
        when(stub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(stub);
        when(stub.getShowtime(any(GetShowtimeRequest.class)))
                .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

        assertThatThrownBy(() -> client.getShowtime(55L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(apiEx.getCode()).isEqualTo("CINEMA_SERVICE_UNAVAILABLE");
                });
    }
}
