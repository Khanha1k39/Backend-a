package com.cinema.booking.api.dto;

import com.cinema.booking.domain.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BookingDto(
        UUID id,
        String userId,
        Long showtimeId,
        String movieTitle,
        String cinemaName,
        String hallName,
        Instant startTime,
        List<BookingSeatDto> seats,
        BigDecimal totalAmount,
        String currency,
        BookingStatus status,
        Instant expiresAt,
        String ticketCode,
        Instant createdAt) {
}
