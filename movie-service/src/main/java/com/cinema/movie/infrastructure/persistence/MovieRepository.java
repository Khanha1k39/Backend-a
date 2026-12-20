package com.cinema.movie.infrastructure.persistence;

import com.cinema.movie.domain.Movie;
import com.cinema.movie.domain.MovieStatus;
import jakarta.persistence.criteria.Join;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MovieRepository extends JpaRepository<Movie, Long>, JpaSpecificationExecutor<Movie> {

    @Query("SELECT DISTINCT g FROM Movie m JOIN m.genres g ORDER BY g ASC")
    List<String> findAllDistinctGenres();

    @Query("""
            SELECT DISTINCT m FROM Movie m
            LEFT JOIN m.genres g
            LEFT JOIN m.cast c
            WHERE LOWER(m.title) LIKE LOWER(CONCAT('%', :q, '%'))
               OR LOWER(m.description) LIKE LOWER(CONCAT('%', :q, '%'))
               OR LOWER(m.director) LIKE LOWER(CONCAT('%', :q, '%'))
               OR LOWER(g) LIKE LOWER(CONCAT('%', :q, '%'))
               OR LOWER(c) LIKE LOWER(CONCAT('%', :q, '%'))
            ORDER BY m.releaseDate DESC, m.id ASC
            """)
    List<Movie> searchByKeyword(@Param("q") String query);

    static Specification<Movie> withFilters(MovieStatus status, String genre) {
        return (root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (genre != null && !genre.isBlank()) {
                query.distinct(true);
                Join<Movie, String> genreJoin = root.join("genres");
                predicates.add(cb.equal(cb.lower(genreJoin), genre.trim().toLowerCase()));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }
}
