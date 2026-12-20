package com.cinema.movie.api;

import com.cinema.movie.domain.MovieStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public record MovieRequest(
        @NotBlank @Size(max = 255) String title,
        @NotBlank @Size(max = 5000) String description,
        @Min(1) @Max(600) int durationMinutes,
        @NotEmpty List<@NotBlank @Size(max = 60) String> genres,
        @NotBlank @Size(max = 255) String director,
        @NotEmpty List<@NotBlank @Size(max = 150) String> cast,
        @NotNull LocalDate releaseDate,
        @NotBlank @Size(max = 500) String posterUrl,
        @Size(max = 500) String trailerUrl,
        @NotNull @DecimalMin("0.0") @DecimalMax("10.0") Double rating,
        @NotBlank @Size(max = 20) String ageRating,
        @NotNull MovieStatus status
) {
}
