package com.cinema.cinema.infrastructure.client;

/** Subset of movie-service's MovieDto needed by cinema-service when scheduling showtimes. */
public record MovieSummary(
        Long id,
        String title,
        int durationMinutes,
        String posterUrl,
        String status
) {
}
