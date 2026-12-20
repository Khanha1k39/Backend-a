package com.cinema.cinema.api;

import com.cinema.cinema.domain.Showtime;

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
        boolean hot
) {
    public static ShowtimeDto from(Showtime showtime) {
        var hall = showtime.getHall();
        var cinema = hall.getCinema();
        return new ShowtimeDto(
                showtime.getId(),
                showtime.getMovieId(),
                showtime.getMovieTitle(),
                showtime.getPosterUrl(),
                cinema.getId(),
                cinema.getName(),
                hall.getId(),
                hall.getName(),
                showtime.getStartTime(),
                showtime.getEndTime(),
                showtime.getBasePrice(),
                showtime.isHot()
        );
    }
}
