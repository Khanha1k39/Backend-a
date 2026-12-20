package com.cinema.booking.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");

    private ShowtimeLayout sampleShowtime() {
        return new ShowtimeLayout(
                1L,
                10L,
                "Interstellar",
                "https://picsum.photos/seed/movie10/400/600",
                2L,
                "CGV Vincom",
                3L,
                "Hall 1",
                NOW.plusSeconds(3600),
                NOW.plusSeconds(10800),
                new BigDecimal("100000"),
                false,
                List.of(
                        new ShowtimeLayout.SeatLayout("A1", "A", 1, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("D5", "D", 5, "VIP", new BigDecimal("150000")),
                        new ShowtimeLayout.SeatLayout("H1", "H", 1, "COUPLE", new BigDecimal("200000"))
                ));
    }

    @Test
    void createPendingCalculatesTotalAcrossSeatTypes() {
        ShowtimeLayout showtime = sampleShowtime();
        Booking booking = Booking.createPending(
                UUID.randomUUID(),
                "user-1",
                "user1@cinema.local",
                "user1",
                showtime,
                showtime.seats(),
                "VND",
                NOW,
                NOW.plusSeconds(600));

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(booking.getTotalAmount()).isEqualByComparingTo("450000");
        assertThat(booking.getCurrency()).isEqualTo("VND");
        assertThat(booking.seatCodes()).containsExactly("A1", "D5", "H1");
        assertThat(Booking.calculateTotal(showtime.seats())).isEqualByComparingTo("450000");
    }

    @ParameterizedTest
    @CsvSource({
            "PENDING, CONFIRMED, true",
            "PENDING, CANCELLED, true",
            "PENDING, EXPIRED, true",
            "PENDING, CHECKED_IN, false",
            "CONFIRMED, CHECKED_IN, true",
            "CONFIRMED, CANCELLED, false",
            "CONFIRMED, EXPIRED, false",
            "CANCELLED, CONFIRMED, false",
            "CANCELLED, EXPIRED, false",
            "EXPIRED, CONFIRMED, false",
            "EXPIRED, CANCELLED, false",
            "CHECKED_IN, CONFIRMED, false",
            "CHECKED_IN, CANCELLED, false"
    })
    void stateTransitionMatrix(BookingStatus from, BookingStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }

    @Test
    void validConfirmThenCheckInLifecycle() {
        ShowtimeLayout showtime = sampleShowtime();
        Booking booking = Booking.createPending(
                UUID.randomUUID(), "user-1", "u@cinema.local", "user1",
                showtime, List.of(showtime.seats().get(0)), "VND", NOW, NOW.plusSeconds(600));

        UUID paymentId = UUID.randomUUID();
        booking.confirm(paymentId, "CIN-ABCDEF12", NOW.plusSeconds(30));

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.getPaymentId()).isEqualTo(paymentId);
        assertThat(booking.getTicketCode()).isEqualTo("CIN-ABCDEF12");

        booking.checkIn(NOW.plusSeconds(120));
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CHECKED_IN);

        assertThatThrownBy(() -> booking.cancel(NOW.plusSeconds(150)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void expiredBookingCannotBeConfirmedOrCancelled() {
        ShowtimeLayout showtime = sampleShowtime();
        Booking booking = Booking.createPending(
                UUID.randomUUID(), "user-1", "u@cinema.local", "user1",
                showtime, List.of(showtime.seats().get(0)), "VND", NOW, NOW.plusSeconds(600));

        booking.expire(NOW.plusSeconds(605));
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.EXPIRED);

        assertThatThrownBy(() -> booking.confirm(UUID.randomUUID(), "CIN-12345678", NOW.plusSeconds(610)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> booking.cancel(NOW.plusSeconds(610)))
                .isInstanceOf(IllegalStateException.class);
    }
}
