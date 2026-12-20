package com.cinema.movie.infrastructure.cache;

import com.cinema.movie.api.MovieDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

/** JSON-friendly wrapper for cached paginated movie results (avoids PageImpl deserialization issues). */
public record CachedMoviePage(List<MovieDto> content, int page, int size, long totalElements) {

    public static CachedMoviePage from(Page<MovieDto> page) {
        return new CachedMoviePage(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    public Page<MovieDto> toPage() {
        return new PageImpl<>(content, PageRequest.of(page, size), totalElements);
    }
}
