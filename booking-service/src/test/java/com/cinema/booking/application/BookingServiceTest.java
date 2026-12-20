package com.cinema.booking.application;

import com.cinema.booking.api.dto.BookingDto;
import com.cinema.booking.api.dto.CreateBookingRequest;
import com.cinema.booking.api.dto.SeatMapResponse;
import com.cinema.booking.config.BookingMetrics;
import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.booking.infrastructure.grpc.ShowtimeClient;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.redis.IdempotencyStore;
import com.cinema.booking.infrastructure.redis.SeatHoldStore;
import com.cinema.booking.infrastructure.redis.SeatUpdatePublisher;
import com.cinema.common.outbox.OutboxWriter;
import com.cinema.common.web.ApiException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock
    private ShowtimeClient showtimeClient;
    @Mock
    private SeatHoldStore seatHoldStore;
    @Mock
    private IdempotencyStore idempotencyStore;
    @Mock
    private VirtualQueueService virtualQueueService;
    @Mock
    private BookingPersistenceService persistenceService;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private OutboxWriter outboxWriter;
    @Mock
    private SeatUpdatePublisher seatUpdatePublisher;

    private BookingMetrics metrics;
    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        BookingProperties props = new BookingProperties(600, 8, 20, 600, 24, 5000, 1000, 30, 2000, "VND");
        metrics = new BookingMetrics(new SimpleMeterRegistry(), bookingRepository);
        bookingService = new BookingService(
                showtimeClient,
                seatHoldStore,
                idempotencyStore,
                virtualQueueService,
                persistenceService,
                bookingRepository,
                outboxWriter,
                seatUpdatePublisher,
                new BookingMapper(),
                metrics,
                props);
    }

    private ShowtimeLayout layout(boolean hot) {
        Instant start = Instant.parse("2026-12-20T12:00:00Z");
        return new ShowtimeLayout(
                42L, 1L, "Dune", "https://picsum.photos/seed/movie1/400/600",
                1L, "CGV", 1L, "Hall A", start, start.plusSeconds(7200),
                new BigDecimal("100000"), hot,
                List.of(
                        new ShowtimeLayout.SeatLayout("A1", "A", 1, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("A2", "A", 2, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("D1", "D", 1, "VIP", new BigDecimal("150000"))
                ));
    }

    @Test
    void getSeatMapMergesLayoutWithRedisStatuses() {
        ShowtimeLayout layout = layout(false);
        when(showtimeClient.getShowtime(42L)).thenReturn(layout);
        when(seatHoldStore.getSeatStatuses(42L, List.of("A1", "A2", "D1")))
                .thenReturn(Map.of("A1", SeatStatus.AVAILABLE, "A2", SeatStatus.HELD, "D1", SeatStatus.SOLD));

        SeatMapResponse response = bookingService.getSeatMap(42L);

        assertThat(response.holdTtlSeconds()).isEqualTo(600);
        assertThat(response.showtime().movieTitle()).isEqualTo("Dune");
        assertThat(response.seats()).extracting("code", "status")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("A1", SeatStatus.AVAILABLE),
                        org.assertj.core.groups.Tuple.tuple("A2", SeatStatus.HELD),
                        org.assertj.core.groups.Tuple.tuple("D1", SeatStatus.SOLD));
    }

    @Test
    void createBookingRejectsConflictWithUnavailableSeats() {
        ShowtimeLayout layout = layout(false);
        when(idempotencyStore.tryAcquire("user-1", "key-1")).thenReturn(new IdempotencyStore.AcquireResult.Acquired());
        when(showtimeClient.getShowtime(42L)).thenReturn(layout);
        when(seatHoldStore.holdSeats(eq(42L), eq(List.of("A1", "A2")), any(UUID.class)))
                .thenReturn(List.of("A2"));

        assertThatThrownBy(() -> bookingService.createBooking(
                new CreateBookingRequest(42L, List.of("A1", "A2")),
                "key-1", null, "user-1", "user1@cinema.local", "user1"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiEx.getCode()).isEqualTo("SEATS_UNAVAILABLE");
                    assertThat(apiEx.getProperties().get("unavailableSeats")).isEqualTo(List.of("A2"));
                });

        verify(idempotencyStore).releaseInProgress("user-1", "key-1");
        verify(persistenceService, never()).persistPendingBooking(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void createBookingReleasesRedisHoldsWhenDbPersistenceFails() {
        ShowtimeLayout layout = layout(false);
        when(idempotencyStore.tryAcquire("user-1", "key-2")).thenReturn(new IdempotencyStore.AcquireResult.Acquired());
        when(showtimeClient.getShowtime(42L)).thenReturn(layout);
        when(seatHoldStore.holdSeats(eq(42L), eq(List.of("A1")), any(UUID.class))).thenReturn(List.of());
        when(persistenceService.persistPendingBooking(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("DB unavailable"));

        assertThatThrownBy(() -> bookingService.createBooking(
                new CreateBookingRequest(42L, List.of("A1")),
                "key-2", null, "user-1", "user1@cinema.local", "user1"))
                .isInstanceOf(RuntimeException.class);

        verify(seatHoldStore).releaseSeats(eq(42L), eq(List.of("A1")), any(UUID.class));
        verify(idempotencyStore).releaseInProgress("user-1", "key-2");
    }

    @Test
    void createBookingRejectsMoreThanEightSeats() {
        List<String> nineSeats = List.of("A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8", "A9");
        assertThatThrownBy(() -> bookingService.createBooking(
                new CreateBookingRequest(42L, nineSeats),
                "key-3", null, "user-1", "u@cinema.local", "user1"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getCode()).isEqualTo("MAX_SEATS_EXCEEDED"));
    }

    @Test
    void createBookingRejectsHotShowtimeWithoutValidQueueToken() {
        ShowtimeLayout hotLayout = layout(true);
        when(idempotencyStore.tryAcquire("user-1", "key-hot")).thenReturn(new IdempotencyStore.AcquireResult.Acquired());
        when(showtimeClient.getShowtime(42L)).thenReturn(hotLayout);
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "QUEUE_TOKEN_REQUIRED", "Token required"))
                .when(virtualQueueService).verifyAdmittedIfHot(hotLayout, null);

        assertThatThrownBy(() -> bookingService.createBooking(
                new CreateBookingRequest(42L, List.of("A1")),
                "key-hot", null, "user-1", "u@cinema.local", "user1"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiEx.getCode()).isEqualTo("QUEUE_TOKEN_REQUIRED");
                });

        verify(idempotencyStore).releaseInProgress("user-1", "key-hot");
    }

    @Test
    void getBookingEnforcesOwnerOrStaffAdmin() {
        ShowtimeLayout layout = layout(false);
        UUID id = UUID.randomUUID();
        Booking booking = Booking.createPending(
                id, "owner-1", "o@cinema.local", "owner",
                layout, List.of(layout.seats().get(0)), "VND", Instant.now(), Instant.now().plusSeconds(600));
        when(bookingRepository.findWithSeatsById(id)).thenReturn(Optional.of(booking));

        assertThatThrownBy(() -> bookingService.getBooking(id, "other-user", false))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        BookingDto staffView = bookingService.getBooking(id, "staff-user", true);
        assertThat(staffView.id()).isEqualTo(id);
    }

    @Test
    void checkInTransitionsConfirmedToCheckedIn() {
        ShowtimeLayout layout = layout(false);
        Booking booking = Booking.createPending(
                UUID.randomUUID(), "owner-1", "o@cinema.local", "owner",
                layout, List.of(layout.seats().get(0)), "VND", Instant.now(), Instant.now().plusSeconds(600));
        booking.confirm(UUID.randomUUID(), "CIN-11223344", Instant.now());

        when(bookingRepository.findWithSeatsByTicketCode("CIN-11223344")).thenReturn(Optional.of(booking));
        when(bookingRepository.saveAndFlush(booking)).thenReturn(booking);

        BookingDto dto = bookingService.checkIn("CIN-11223344");
        assertThat(dto.status()).isEqualTo(BookingStatus.CHECKED_IN);
    }
}
