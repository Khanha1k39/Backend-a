package com.cinema.booking.api.dto;

import com.cinema.booking.domain.BookingStatus;

import java.math.BigDecimal;
import java.util.Map;

public record BookingStatsDto(
        long totalBookings,
        Map<BookingStatus, Long> countsByStatus,
        BigDecimal totalRevenue,
        String currency) {
}
