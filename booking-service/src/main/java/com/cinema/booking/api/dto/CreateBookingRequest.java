package com.cinema.booking.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateBookingRequest(
        @NotNull(message = "showtimeId is required")
        Long showtimeId,

        @NotEmpty(message = "At least one seat must be selected")
        @Size(max = 8, message = "A maximum of 8 seats can be booked at once")
        List<@NotBlank(message = "Seat code must not be blank") String> seatCodes) {
}
