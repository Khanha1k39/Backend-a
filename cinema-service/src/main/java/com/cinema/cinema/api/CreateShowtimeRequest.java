package com.cinema.cinema.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;

public record CreateShowtimeRequest(
        @NotNull Long movieId,
        @NotNull Long hallId,
        @NotNull Instant startTime,
        @NotNull @DecimalMin(value = "1000", message = "basePrice must be at least 1000 VND") BigDecimal basePrice,
        boolean hot
) {
}
