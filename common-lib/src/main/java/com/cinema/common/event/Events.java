package com.cinema.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** All integration event payloads (the {@code payload} field of {@link EventEnvelope}). */
public final class Events {

    private Events() {
    }

    public record SeatLine(String code, String type, BigDecimal price) {
    }

    // ---------------- booking.events ----------------

    public record BookingCreated(
            UUID bookingId,
            String userId,
            String userEmail,
            String username,
            Long showtimeId,
            String movieTitle,
            String cinemaName,
            String hallName,
            Instant startTime,
            List<SeatLine> seats,
            BigDecimal totalAmount,
            String currency,
            Instant expiresAt) {
    }

    public record BookingConfirmed(
            UUID bookingId,
            UUID paymentId,
            String userId,
            String userEmail,
            String username,
            Long showtimeId,
            String movieTitle,
            String cinemaName,
            String hallName,
            Instant startTime,
            List<SeatLine> seats,
            BigDecimal totalAmount,
            String currency,
            String ticketCode) {
    }

    public record BookingCancelled(UUID bookingId, String userId, String userEmail, String reason) {
    }

    public record BookingExpired(UUID bookingId, String userId, String userEmail) {
    }

    public record RefundRequested(UUID bookingId, UUID paymentId, String reason) {
    }

    // ---------------- payment.events ----------------

    public record PaymentSucceeded(
            UUID bookingId,
            UUID paymentId,
            BigDecimal amount,
            String currency,
            String provider,
            String transactionRef) {
    }

    public record PaymentFailed(UUID bookingId, UUID paymentId, String reason) {
    }

    public record PaymentRefunded(
            UUID bookingId,
            UUID paymentId,
            String userId,
            String userEmail,
            BigDecimal amount,
            String currency) {
    }
}
