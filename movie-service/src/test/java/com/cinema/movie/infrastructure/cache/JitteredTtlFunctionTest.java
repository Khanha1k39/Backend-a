package com.cinema.movie.infrastructure.cache;

import com.cinema.movie.api.MovieDto;
import com.cinema.movie.domain.MovieStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JitteredTtlFunctionTest {

    @Test
    void positiveEntryUsesBaseTtlWithRandomJitter() {
        JitteredTtlFunction ttlFn = new JitteredTtlFunction(Duration.ofMinutes(10), Duration.ofSeconds(30), 0.2);
        MovieCacheEntry positive = MovieCacheEntry.of(new MovieDto(
                1L, "Mai", "Desc", 131, List.of("Drama"), "Director", List.of("Actor"),
                LocalDate.of(2024, 2, 10), "https://picsum.photos/seed/movie1/400/600",
                null, 8.6, "T18", MovieStatus.NOW_SHOWING));

        Set<Long> observedMillis = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            Duration ttl = ttlFn.getTimeToLive(1L, positive);
            assertThat(ttl).isBetween(Duration.ofMinutes(8), Duration.ofMinutes(12));
            observedMillis.add(ttl.toMillis());
        }
        assertThat(observedMillis.size()).isGreaterThan(1);
    }

    @Test
    void negativeEntryUsesShortNotFoundTtlWithJitter() {
        JitteredTtlFunction ttlFn = new JitteredTtlFunction(Duration.ofMinutes(10), Duration.ofSeconds(30), 0.2);

        Duration ttl = ttlFn.getTimeToLive(999L, MovieCacheEntry.notFound());

        assertThat(ttl).isBetween(Duration.ofSeconds(24), Duration.ofSeconds(36));
    }
}
