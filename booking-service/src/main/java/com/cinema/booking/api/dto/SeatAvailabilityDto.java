package com.cinema.booking.api.dto;

import com.cinema.booking.domain.SeatStatus;

import java.math.BigDecimal;

public record SeatAvailabilityDto(
        String code,
        String row,
        int number,
        String type,
        BigDecimal price,
        SeatStatus status) {
}
