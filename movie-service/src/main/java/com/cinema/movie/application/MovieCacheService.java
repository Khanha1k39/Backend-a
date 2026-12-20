package com.cinema.movie.application;

import com.cinema.movie.api.MovieDto;
import com.cinema.movie.domain.MovieStatus;
import com.cinema.movie.infrastructure.cache.CachedGenres;
import com.cinema.movie.infrastructure.cache.CachedMoviePage;
import com.cinema.movie.infrastructure.cache.MovieCacheConfig;
import com.cinema.movie.infrastructure.cache.MovieCacheEntry;
import com.cinema.movie.infrastructure.persistence.MovieRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dedicated Spring bean for cache-aside lookups and evictions so Spring AOP proxies
 * always intercept calls (avoiding self-invocation pitfalls) and {@code sync = true}
 * serializes concurrent cache misses per key to prevent cache stampedes.
 */
@Service
public class MovieCacheService {

    private final MovieRepository movieRepository;

    public MovieCacheService(MovieRepository movieRepository) {
        this.movieRepository = movieRepository;
    }

    @Cacheable(cacheNames = MovieCacheConfig.MOVIE_BY_ID_CACHE, key = "#id", sync = true)
    @Transactional(readOnly = true)
    public MovieCacheEntry loadMovieById(Long id) {
        return movieRepository.findById(id)
                .map(MovieDto::from)
                .map(MovieCacheEntry::of)
                .orElseGet(MovieCacheEntry::notFound);
    }

    @Cacheable(
            cacheNames = MovieCacheConfig.MOVIE_LIST_CACHE,
            key = "(#status != null ? #status.name() : 'ALL') + ':' + (#genre != null ? #genre.trim().toLowerCase() : '') + ':' + #page + ':' + #size",
            sync = true
    )
    @Transactional(readOnly = true)
    public CachedMoviePage loadMoviePage(MovieStatus status, String genre, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id"));
        Page<MovieDto> result = movieRepository
                .findAll(MovieRepository.withFilters(status, genre), pageable)
                .map(MovieDto::from);
        return CachedMoviePage.from(result);
    }

    @Cacheable(cacheNames = MovieCacheConfig.MOVIE_GENRES_CACHE, key = "'all'", sync = true)
    @Transactional(readOnly = true)
    public CachedGenres loadGenres() {
        return new CachedGenres(movieRepository.findAllDistinctGenres());
    }

    @Caching(evict = {
            @CacheEvict(cacheNames = MovieCacheConfig.MOVIE_BY_ID_CACHE, key = "#id"),
            @CacheEvict(cacheNames = {MovieCacheConfig.MOVIE_LIST_CACHE, MovieCacheConfig.MOVIE_GENRES_CACHE}, allEntries = true)
    })
    public void evictMovieAndLists(Long id) {
        // Handled by Spring Cache aspect
    }
}
