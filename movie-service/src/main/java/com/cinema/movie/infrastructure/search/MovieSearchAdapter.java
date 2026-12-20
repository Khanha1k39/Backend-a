package com.cinema.movie.infrastructure.search;

import com.cinema.movie.api.MovieDto;

import java.util.List;

/** Port for full-text movie search & indexing so Elasticsearch can be toggled cleanly. */
public interface MovieSearchAdapter {

    List<MovieDto> search(String query);

    void index(MovieDto movie);

    void deleteById(Long id);

    void reindexAll(List<MovieDto> movies);
}
