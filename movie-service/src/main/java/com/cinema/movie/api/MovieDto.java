package com.cinema.movie.api;

import com.cinema.movie.domain.Movie;
import com.cinema.movie.domain.MovieStatus;

import java.time.LocalDate;
import java.util.List;

public record MovieDto(
        Long id,
        String title,
        String description,
        int durationMinutes,
        List<String> genres,
        String director,
        List<String> cast,
        LocalDate releaseDate,
        String posterUrl,
        String trailerUrl,
        Double rating,
        String ageRating,
        MovieStatus status
) {
    public static MovieDto from(Movie movie) {
        return new MovieDto(
                movie.getId(),
                movie.getTitle(),
                movie.getDescription(),
                movie.getDurationMinutes(),
                List.copyOf(movie.getGenres()),
                movie.getDirector(),
                List.copyOf(movie.getCast()),
                movie.getReleaseDate(),
                movie.getPosterUrl(),
                movie.getTrailerUrl(),
                movie.getRating(),
                movie.getAgeRating(),
                movie.getStatus()
        );
    }
}
