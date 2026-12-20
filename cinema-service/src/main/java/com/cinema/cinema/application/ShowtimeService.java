package com.cinema.cinema.application;

import com.cinema.cinema.api.CreateShowtimeRequest;
import com.cinema.cinema.api.SeatPriceDto;
import com.cinema.cinema.api.ShowtimeDetailDto;
import com.cinema.cinema.api.ShowtimeDto;
import com.cinema.cinema.domain.Hall;
import com.cinema.cinema.domain.Showtime;
import com.cinema.cinema.infrastructure.client.MovieCatalogGateway;
import com.cinema.cinema.infrastructure.client.MovieSummary;
import com.cinema.cinema.infrastructure.persistence.HallRepository;
import com.cinema.cinema.infrastructure.persistence.SeatRepository;
import com.cinema.cinema.infrastructure.persistence.ShowtimeRepository;
import com.cinema.common.web.ApiException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class ShowtimeService {

    public static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ShowtimeRepository showtimeRepository;
    private final HallRepository hallRepository;
    private final SeatRepository seatRepository;
    private final MovieCatalogGateway movieCatalogGateway;

    public ShowtimeService(ShowtimeRepository showtimeRepository,
                           HallRepository hallRepository,
                           SeatRepository seatRepository,
                           MovieCatalogGateway movieCatalogGateway) {
        this.showtimeRepository = showtimeRepository;
        this.hallRepository = hallRepository;
        this.seatRepository = seatRepository;
        this.movieCatalogGateway = movieCatalogGateway;
    }

    @Transactional(readOnly = true)
    public List<ShowtimeDto> search(Long movieId, Long cinemaId, LocalDate date) {
        Instant fromInclusive = null;
        Instant toExclusive = null;
        if (date != null) {
            fromInclusive = date.atStartOfDay(VIETNAM_ZONE).toInstant();
            toExclusive = date.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant();
        }
        return showtimeRepository
                .findAll(
                        ShowtimeRepository.withFilters(movieId, cinemaId, fromInclusive, toExclusive),
                        Sort.by(Sort.Direction.ASC, "startTime", "id"))
                .stream()
                .map(ShowtimeDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ShowtimeDetailDto getShowtimeDetail(Long id) {
        Showtime showtime = showtimeRepository.findByIdWithHallAndCinema(id)
                .orElseThrow(() -> ApiException.notFound("Showtime", id));

        List<SeatPriceDto> seats = seatRepository
                .findByHallIdOrderByRowLabelAscSeatNumberAsc(showtime.getHall().getId())
                .stream()
                .map(seat -> SeatPriceDto.from(seat, showtime.getBasePrice()))
                .toList();

        return ShowtimeDetailDto.from(showtime, seats);
    }

    @Transactional
    public ShowtimeDto create(CreateShowtimeRequest req) {
        Hall hall = hallRepository.findByIdWithCinema(req.hallId())
                .orElseThrow(() -> ApiException.notFound("Hall", req.hallId()));

        MovieSummary movie = movieCatalogGateway.getMovieOrThrow(req.movieId());
        Instant endTime = req.startTime().plus(Duration.ofMinutes(movie.durationMinutes()));

        if (showtimeRepository.existsOverlapping(hall.getId(), req.startTime(), endTime)) {
            throw ApiException.conflict(
                    "SHOWTIME_OVERLAP",
                    "Hall %d already has a showtime overlapping [%s, %s]"
                            .formatted(hall.getId(), req.startTime(), endTime)
            );
        }

        BigDecimal normalizedPrice = req.basePrice().setScale(0, RoundingMode.HALF_UP);
        Showtime showtime = Showtime.builder()
                .movieId(movie.id())
                .movieTitle(movie.title())
                .posterUrl(movie.posterUrl())
                .hall(hall)
                .startTime(req.startTime())
                .endTime(endTime)
                .basePrice(normalizedPrice)
                .hot(req.hot())
                .build();

        return ShowtimeDto.from(showtimeRepository.save(showtime));
    }

    @Transactional
    public ShowtimeDto updateHotFlag(Long id, boolean hot) {
        Showtime showtime = showtimeRepository.findByIdWithHallAndCinema(id)
                .orElseThrow(() -> ApiException.notFound("Showtime", id));
        showtime.setHot(hot);
        return ShowtimeDto.from(showtimeRepository.save(showtime));
    }
}
