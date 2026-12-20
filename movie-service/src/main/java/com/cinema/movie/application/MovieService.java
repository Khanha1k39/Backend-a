package com.cinema.movie.application;

import com.cinema.common.web.ApiException;
import com.cinema.movie.api.MovieDto;
import com.cinema.movie.api.MovieRequest;
import com.cinema.movie.domain.Movie;
import com.cinema.movie.domain.MovieChangedEvent;
import com.cinema.movie.domain.MovieStatus;
import com.cinema.movie.infrastructure.cache.MovieCacheEntry;
import com.cinema.movie.infrastructure.persistence.MovieRepository;
import com.cinema.movie.infrastructure.search.MovieSearchAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

@Service
public class MovieService {

    private static final Logger log = LoggerFactory.getLogger(MovieService.class);

    private final MovieRepository movieRepository;
    private final MovieCacheService cacheService;
    private final ApplicationEventPublisher eventPublisher;
    private final Optional<MovieSearchAdapter> searchAdapter;

    public MovieService(MovieRepository movieRepository,
                        MovieCacheService cacheService,
                        ApplicationEventPublisher eventPublisher,
                        Optional<MovieSearchAdapter> searchAdapter) {
        this.movieRepository = movieRepository;
        this.cacheService = cacheService;
        this.eventPublisher = eventPublisher;
        this.searchAdapter = searchAdapter;
    }

    public Page<MovieDto> list(MovieStatus status, String genre, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        return cacheService.loadMoviePage(status, genre, safePage, safeSize).toPage();
    }

    public MovieDto getById(Long id) {
        MovieCacheEntry entry = cacheService.loadMovieById(id);
        if (entry == null || !entry.found() || entry.movie() == null) {
            throw ApiException.notFound("Movie", id);
        }
        return entry.movie();
    }

    public List<String> getGenres() {
        return cacheService.loadGenres().genres();
    }

    @Transactional(readOnly = true)
    public List<MovieDto> search(String query) {
        if (query == null || query.isBlank()) {
            return list(null, null, 0, 20).getContent();
        }
        String trimmed = query.trim();
        if (searchAdapter.isPresent()) {
            try {
                return searchAdapter.get().search(trimmed);
            } catch (Exception ex) {
                log.warn("Elasticsearch search failed for q='{}'; falling back to PostgreSQL ILIKE: {}",
                        trimmed, ex.getMessage());
            }
        } else {
            log.warn("Elasticsearch is disabled; executing PostgreSQL ILIKE search for q='{}'", trimmed);
        }
        return movieRepository.searchByKeyword(trimmed).stream()
                .map(MovieDto::from)
                .toList();
    }

    @Transactional
    public MovieDto create(MovieRequest req) {
        Movie movie = Movie.builder()
                .title(req.title().trim())
                .description(req.description().trim())
                .durationMinutes(req.durationMinutes())
                .genres(new LinkedHashSet<>(req.genres().stream().map(String::trim).toList()))
                .director(req.director().trim())
                .cast(new ArrayList<>(req.cast().stream().map(String::trim).toList()))
                .releaseDate(req.releaseDate())
                .posterUrl(req.posterUrl().trim())
                .trailerUrl(req.trailerUrl() != null ? req.trailerUrl().trim() : null)
                .rating(req.rating())
                .ageRating(req.ageRating().trim())
                .status(req.status())
                .build();

        Movie saved = movieRepository.save(movie);
        MovieDto dto = MovieDto.from(saved);
        cacheService.evictMovieAndLists(saved.getId());
        eventPublisher.publishEvent(new MovieChangedEvent(saved.getId(), MovieChangedEvent.ChangeType.UPSERT, dto));
        return dto;
    }

    @Transactional
    public MovieDto update(Long id, MovieRequest req) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Movie", id));

        movie.setTitle(req.title().trim());
        movie.setDescription(req.description().trim());
        movie.setDurationMinutes(req.durationMinutes());
        movie.setGenres(new LinkedHashSet<>(req.genres().stream().map(String::trim).toList()));
        movie.setDirector(req.director().trim());
        movie.setCast(new ArrayList<>(req.cast().stream().map(String::trim).toList()));
        movie.setReleaseDate(req.releaseDate());
        movie.setPosterUrl(req.posterUrl().trim());
        movie.setTrailerUrl(req.trailerUrl() != null ? req.trailerUrl().trim() : null);
        movie.setRating(req.rating());
        movie.setAgeRating(req.ageRating().trim());
        movie.setStatus(req.status());

        Movie saved = movieRepository.save(movie);
        MovieDto dto = MovieDto.from(saved);
        cacheService.evictMovieAndLists(id);
        eventPublisher.publishEvent(new MovieChangedEvent(id, MovieChangedEvent.ChangeType.UPSERT, dto));
        return dto;
    }

    @Transactional
    public void delete(Long id) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Movie", id));
        movieRepository.delete(movie);
        cacheService.evictMovieAndLists(id);
        eventPublisher.publishEvent(new MovieChangedEvent(id, MovieChangedEvent.ChangeType.DELETE, null));
    }
}
