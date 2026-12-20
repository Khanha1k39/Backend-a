package com.cinema.booking.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of showtime metadata and full seat layout fetched from cinema-service via gRPC.
 */
public record ShowtimeLayout(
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
        boolean hot,
        List<SeatLayout> seats) {

    public record SeatLayout(
            String code,
            String row,
            int number,
            String type,
            BigDecimal price) {
    }

    public Map<String, SeatLayout> seatMap() {
        Map<String, SeatLayout> byCode = new LinkedHashMap<>(seats.size());
        for (SeatLayout seat : seats) {
            byCode.put(seat.code(), seat);
        }
        return byCode;
    }
}
