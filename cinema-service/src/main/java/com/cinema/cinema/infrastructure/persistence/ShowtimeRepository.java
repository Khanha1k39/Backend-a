package com.cinema.cinema.infrastructure.persistence;

import com.cinema.cinema.domain.Showtime;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long>, JpaSpecificationExecutor<Showtime> {

    boolean existsByStartTimeAfter(Instant instant);

    @Query("""
            SELECT COUNT(s) > 0 FROM Showtime s
            WHERE s.hall.id = :hallId
              AND s.startTime < :endTime
              AND s.endTime > :startTime
            """)
    boolean existsOverlapping(@Param("hallId") Long hallId,
                              @Param("startTime") Instant startTime,
                              @Param("endTime") Instant endTime);

    @Query("SELECT s FROM Showtime s JOIN FETCH s.hall h JOIN FETCH h.cinema WHERE s.id = :id")
    Optional<Showtime> findByIdWithHallAndCinema(@Param("id") Long id);

    static Specification<Showtime> withFilters(Long movieId, Long cinemaId, Instant fromInclusive, Instant toExclusive) {
        return (root, query, cb) -> {
            Join<?, ?> hallJoin;
            if (Long.class != query.getResultType() && long.class != query.getResultType()) {
                Fetch<Object, Object> hallFetch = root.fetch("hall", JoinType.INNER);
                hallFetch.fetch("cinema", JoinType.INNER);
                hallJoin = (Join<?, ?>) hallFetch;
            } else {
                hallJoin = root.join("hall", JoinType.INNER);
            }
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (movieId != null) {
                predicates.add(cb.equal(root.get("movieId"), movieId));
            }
            if (cinemaId != null) {
                predicates.add(cb.equal(hallJoin.get("cinema").get("id"), cinemaId));
            }
            if (fromInclusive != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), fromInclusive));
            }
            if (toExclusive != null) {
                predicates.add(cb.lessThan(root.get("startTime"), toExclusive));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }
}
