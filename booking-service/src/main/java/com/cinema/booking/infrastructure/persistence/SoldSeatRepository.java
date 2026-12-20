package com.cinema.booking.infrastructure.persistence;

import com.cinema.booking.domain.SoldSeat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SoldSeatRepository extends JpaRepository<SoldSeat, Long> {

    @Query("SELECT s.seatCode FROM SoldSeat s WHERE s.showtimeId = :showtimeId")
    List<String> findSeatCodesByShowtimeId(@Param("showtimeId") Long showtimeId);
}
