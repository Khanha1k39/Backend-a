package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.domain.SeatStatus;

import java.util.List;

/**
 * Payload published over Redis Pub/Sub channel {@code seat-updates} and relayed to STOMP topic
 * {@code /topic/showtimes/{showtimeId}/seats} (SPEC §6).
 */
public record SeatUpdateMessage(
        Long showtimeId,
        List<String> seatCodes,
        SeatStatus status) {
}
