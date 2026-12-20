package com.cinema.cinema.application;

import com.cinema.cinema.api.CinemaDto;
import com.cinema.cinema.api.HallDto;
import com.cinema.cinema.infrastructure.persistence.CinemaRepository;
import com.cinema.cinema.infrastructure.persistence.HallRepository;
import com.cinema.cinema.infrastructure.persistence.SeatRepository;
import com.cinema.common.web.ApiException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CinemaService {

    private final CinemaRepository cinemaRepository;
    private final HallRepository hallRepository;
    private final SeatRepository seatRepository;

    public CinemaService(CinemaRepository cinemaRepository,
                         HallRepository hallRepository,
                         SeatRepository seatRepository) {
        this.cinemaRepository = cinemaRepository;
        this.hallRepository = hallRepository;
        this.seatRepository = seatRepository;
    }

    @Transactional(readOnly = true)
    public List<CinemaDto> listCinemas() {
        return cinemaRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(CinemaDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<HallDto> listHallsByCinema(Long cinemaId) {
        if (!cinemaRepository.existsById(cinemaId)) {
            throw ApiException.notFound("Cinema", cinemaId);
        }
        return hallRepository.findByCinemaIdOrderByIdAsc(cinemaId).stream()
                .map(hall -> HallDto.from(hall, seatRepository.countByHallId(hall.getId())))
                .toList();
    }
}
