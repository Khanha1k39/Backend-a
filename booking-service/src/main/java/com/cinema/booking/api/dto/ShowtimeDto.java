package com.cinema.booking.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record ShowtimeDto(
        Long id,
        Long movieId,
        String movieTitle,
        String posterUrl,
        Long cinemaId,
        String cinemaName,
        Long hallId,
        String hallName,
        Instant startTime,
        Instant endTime,
        BigDecimal basePrice,
        boolean hot) {
}
