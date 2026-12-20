package com.cinema.booking.api.dto;

import java.util.List;

public record SeatMapResponse(
        ShowtimeDto showtime,
        long holdTtlSeconds,
        List<SeatAvailabilityDto> seats) {
}
