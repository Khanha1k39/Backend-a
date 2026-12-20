package com.cinema.cinema.application;

import com.cinema.cinema.domain.Hall;
import com.cinema.cinema.domain.Showtime;
import com.cinema.cinema.infrastructure.persistence.HallRepository;
import com.cinema.cinema.infrastructure.persistence.ShowtimeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds non-overlapping showtimes for movies 1..7 across today + next 6 days if no future showtimes exist.
 * Movie metadata is denormalized from a static map matching {@code movie-service/V2__seed.sql} so startup
 * never blocks on inter-service HTTP calls.
 */
@Component
@ConditionalOnProperty(prefix = "app.seeder", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ShowtimeSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ShowtimeSeeder.class);

    public record SeedMovie(long id, String title, int durationMinutes, String posterUrl) {
    }

    /** Matches movie-service V2__seed.sql IDs 1..7 (NOW_SHOWING). */
    public static final List<SeedMovie> SEED_MOVIES = List.of(
            new SeedMovie(1L, "Mai", 131, "https://picsum.photos/seed/movie1/400/600"),
            new SeedMovie(2L, "Đào, Phở và Piano", 100, "https://picsum.photos/seed/movie2/400/600"),
            new SeedMovie(3L, "Lật Mặt 7: Một Điều Ước", 138, "https://picsum.photos/seed/movie3/400/600"),
            new SeedMovie(4L, "Dune: Hành Tinh Cát - Phần Hai", 166, "https://picsum.photos/seed/movie4/400/600"),
            new SeedMovie(5L, "Exhuma: Quật Mộ Trùng Ma", 134, "https://picsum.photos/seed/movie5/400/600"),
            new SeedMovie(6L, "Kung Fu Panda 4", 94, "https://picsum.photos/seed/movie6/400/600"),
            new SeedMovie(7L, "Godzilla x Kong: Đế Chế Mới", 115, "https://picsum.photos/seed/movie7/400/600")
    );

    // 3h30m spacing guarantees zero overlaps even for the longest movie (166m) + turnaround
    private static final List<LocalTime> DAILY_SLOTS = List.of(
            LocalTime.of(10, 0),
            LocalTime.of(13, 30),
            LocalTime.of(17, 0),
            LocalTime.of(20, 30)
    );

    private static final List<BigDecimal> SLOT_PRICES = List.of(
            BigDecimal.valueOf(75_000),
            BigDecimal.valueOf(85_000),
            BigDecimal.valueOf(95_000),
            BigDecimal.valueOf(105_000)
    );

    private final ShowtimeRepository showtimeRepository;
    private final HallRepository hallRepository;

    public ShowtimeSeeder(ShowtimeRepository showtimeRepository, HallRepository hallRepository) {
        this.showtimeRepository = showtimeRepository;
        this.hallRepository = hallRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (showtimeRepository.existsByStartTimeAfter(Instant.now())) {
            log.info("Future showtimes already exist; skipping ShowtimeSeeder");
            return;
        }

        List<Hall> halls = hallRepository.findAllWithCinema();
        if (halls.isEmpty()) {
            log.warn("No halls found in database; skipping ShowtimeSeeder");
            return;
        }

        LocalDate today = LocalDate.now(ShowtimeService.VIETNAM_ZONE);
        List<Showtime> toInsert = new ArrayList<>();

        for (int dayOffset = 0; dayOffset < 7; dayOffset++) {
            LocalDate date = today.plusDays(dayOffset);
            int hotHallIndex = dayOffset % halls.size();

            for (int hallIdx = 0; hallIdx < halls.size(); hallIdx++) {
                Hall hall = halls.get(hallIdx);
                boolean isImax = hall.getName().toUpperCase().contains("IMAX");

                for (int slotIdx = 0; slotIdx < DAILY_SLOTS.size(); slotIdx++) {
                    int movieIdx = (dayOffset * 3 + hallIdx * DAILY_SLOTS.size() + slotIdx) % SEED_MOVIES.size();
                    SeedMovie movie = SEED_MOVIES.get(movieIdx);

                    Instant start = date.atTime(DAILY_SLOTS.get(slotIdx))
                            .atZone(ShowtimeService.VIETNAM_ZONE)
                            .toInstant();
                    Instant end = start.plus(Duration.ofMinutes(movie.durationMinutes()));

                    BigDecimal basePrice = SLOT_PRICES.get(slotIdx);
                    if (isImax) {
                        basePrice = basePrice.add(BigDecimal.valueOf(5_000));
                    }

                    // Exactly one hot showtime per day (prime-time 20:30 slot)
                    boolean hot = (hallIdx == hotHallIndex) && (slotIdx == DAILY_SLOTS.size() - 1);

                    toInsert.add(Showtime.builder()
                            .movieId(movie.id())
                            .movieTitle(movie.title())
                            .posterUrl(movie.posterUrl())
                            .hall(hall)
                            .startTime(start)
                            .endTime(end)
                            .basePrice(basePrice)
                            .hot(hot)
                            .build());
                }
            }
        }

        showtimeRepository.saveAll(toInsert);
        log.info("Seeded {} showtimes across {} days and {} halls", toInsert.size(), 7, halls.size());
    }
}
