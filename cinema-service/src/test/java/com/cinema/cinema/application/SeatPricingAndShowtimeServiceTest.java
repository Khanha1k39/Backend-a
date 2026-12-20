package com.cinema.cinema.application;

import com.cinema.cinema.api.CreateShowtimeRequest;
import com.cinema.cinema.api.ShowtimeDto;
import com.cinema.cinema.domain.Cinema;
import com.cinema.cinema.domain.Hall;
import com.cinema.cinema.domain.SeatType;
import com.cinema.cinema.domain.Showtime;
import com.cinema.cinema.infrastructure.client.MovieCatalogGateway;
import com.cinema.cinema.infrastructure.client.MovieSummary;
import com.cinema.cinema.infrastructure.persistence.HallRepository;
import com.cinema.cinema.infrastructure.persistence.SeatRepository;
import com.cinema.cinema.infrastructure.persistence.ShowtimeRepository;
import com.cinema.common.web.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeatPricingAndShowtimeServiceTest {

    @Mock
    private ShowtimeRepository showtimeRepository;
    @Mock
    private HallRepository hallRepository;
    @Mock
    private SeatRepository seatRepository;
    @Mock
    private MovieCatalogGateway movieCatalogGateway;

    private ShowtimeService showtimeService;

    @BeforeEach
    void setUp() {
        showtimeService = new ShowtimeService(showtimeRepository, hallRepository, seatRepository, movieCatalogGateway);
    }

    @Test
    void seatTypeCalculatesVndPriceWithScaleZero() {
        BigDecimal base = BigDecimal.valueOf(75_000);
        assertThat(SeatType.STANDARD.priceFor(base)).isEqualByComparingTo("75000");
        assertThat(SeatType.VIP.priceFor(base)).isEqualByComparingTo("112500");
        assertThat(SeatType.COUPLE.priceFor(base)).isEqualByComparingTo("150000");
        assertThat(SeatType.VIP.priceFor(base).scale()).isZero();
    }

    @Test
    void createRejectsOverlappingShowtimeWith409Conflict() {
        Cinema cinema = Cinema.builder().id(1L).name("CGV").address("HN").city("Hà Nội").build();
        Hall hall = Hall.builder().id(1L).cinema(cinema).name("Phòng 1").rows(8).cols(10).build();
        Instant start = Instant.parse("2026-12-20T12:00:00Z");
        Instant expectedEnd = Instant.parse("2026-12-20T14:11:00Z");

        when(hallRepository.findByIdWithCinema(1L)).thenReturn(Optional.of(hall));
        when(movieCatalogGateway.getMovieOrThrow(1L)).thenReturn(
                new MovieSummary(1L, "Mai", 131, "https://picsum.photos/seed/movie1/400/600", "NOW_SHOWING"));
        when(showtimeRepository.existsOverlapping(1L, start, expectedEnd)).thenReturn(true);

        CreateShowtimeRequest req = new CreateShowtimeRequest(1L, 1L, start, BigDecimal.valueOf(90_000), false);

        assertThatThrownBy(() -> showtimeService.create(req))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiEx.getCode()).isEqualTo("SHOWTIME_OVERLAP");
                });
    }

    @Test
    void createPersistsNonOverlappingShowtimeWithComputedEndTime() {
        Cinema cinema = Cinema.builder().id(1L).name("CGV").address("HN").city("Hà Nội").build();
        Hall hall = Hall.builder().id(1L).cinema(cinema).name("Phòng 1").rows(8).cols(10).build();
        Instant start = Instant.parse("2026-12-20T12:00:00Z");
        Instant expectedEnd = Instant.parse("2026-12-20T14:11:00Z");

        when(hallRepository.findByIdWithCinema(1L)).thenReturn(Optional.of(hall));
        when(movieCatalogGateway.getMovieOrThrow(1L)).thenReturn(
                new MovieSummary(1L, "Mai", 131, "https://picsum.photos/seed/movie1/400/600", "NOW_SHOWING"));
        when(showtimeRepository.existsOverlapping(1L, start, expectedEnd)).thenReturn(false);
        when(showtimeRepository.save(any(Showtime.class))).thenAnswer(inv -> {
            Showtime s = inv.getArgument(0);
            s.setId(42L);
            return s;
        });

        ShowtimeDto created = showtimeService.create(
                new CreateShowtimeRequest(1L, 1L, start, BigDecimal.valueOf(95_000), true));

        assertThat(created.id()).isEqualTo(42L);
        assertThat(created.movieTitle()).isEqualTo("Mai");
        assertThat(created.endTime()).isEqualTo(expectedEnd);
        assertThat(created.hot()).isTrue();
        verify(showtimeRepository).save(any(Showtime.class));
    }
}
