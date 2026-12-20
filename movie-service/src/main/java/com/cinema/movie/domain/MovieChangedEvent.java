package com.cinema.movie.domain;

import com.cinema.movie.api.MovieDto;

/**
 * Domain event published inside a write transaction and consumed after commit
 * to keep Elasticsearch synchronized without rolling back database commits.
 */
public record MovieChangedEvent(Long movieId, ChangeType changeType, MovieDto snapshot) {

    public enum ChangeType {
        UPSERT,
        DELETE
    }
}
