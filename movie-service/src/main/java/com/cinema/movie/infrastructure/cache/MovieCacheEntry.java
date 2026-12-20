package com.cinema.movie.infrastructure.cache;

import com.cinema.movie.api.MovieDto;

/**
 * Cache wrapper for single-movie lookups so non-existent IDs can be cached briefly
 * as negative entries (mitigating cache penetration without caching raw nulls).
 */
public record MovieCacheEntry(boolean found, MovieDto movie) {

    public static MovieCacheEntry of(MovieDto movie) {
        return new MovieCacheEntry(true, movie);
    }

    public static MovieCacheEntry notFound() {
        return new MovieCacheEntry(false, null);
    }
}
