package com.cinema.cinema.infrastructure.persistence;

import com.cinema.cinema.domain.Seat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByHallIdOrderByRowLabelAscSeatNumberAsc(Long hallId);

    int countByHallId(Long hallId);
}
