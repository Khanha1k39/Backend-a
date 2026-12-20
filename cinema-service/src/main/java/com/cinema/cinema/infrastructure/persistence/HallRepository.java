package com.cinema.cinema.infrastructure.persistence;

import com.cinema.cinema.domain.Hall;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface HallRepository extends JpaRepository<Hall, Long> {

    List<Hall> findByCinemaIdOrderByIdAsc(Long cinemaId);

    @Query("SELECT h FROM Hall h JOIN FETCH h.cinema WHERE h.id = :id")
    Optional<Hall> findByIdWithCinema(@Param("id") Long id);

    @Query("SELECT h FROM Hall h JOIN FETCH h.cinema ORDER BY h.id ASC")
    List<Hall> findAllWithCinema();
}
