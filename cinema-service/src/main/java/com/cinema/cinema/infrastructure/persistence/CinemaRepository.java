package com.cinema.cinema.infrastructure.persistence;

import com.cinema.cinema.domain.Cinema;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CinemaRepository extends JpaRepository<Cinema, Long> {
}
