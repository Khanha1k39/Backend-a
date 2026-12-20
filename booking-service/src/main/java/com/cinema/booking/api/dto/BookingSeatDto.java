package com.cinema.booking.api.dto;

import java.math.BigDecimal;

public record BookingSeatDto(
        String code,
        String type,
        BigDecimal price) {
}
