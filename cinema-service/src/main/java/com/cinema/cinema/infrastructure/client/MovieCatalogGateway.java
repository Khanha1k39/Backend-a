package com.cinema.cinema.infrastructure.client;

import com.cinema.common.web.ApiException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Wraps {@link MovieServiceClient} with a Resilience4j circuit breaker so admin showtime creation
 * fails fast with a clear RFC 7807 503 ProblemDetail when movie-service is degraded, while allowing
 * genuine 404 Not Found responses to pass through without tripping the breaker.
 */
@Component
public class MovieCatalogGateway {

    private static final Logger log = LoggerFactory.getLogger(MovieCatalogGateway.class);

    private final MovieServiceClient movieServiceClient;

    public MovieCatalogGateway(MovieServiceClient movieServiceClient) {
        this.movieServiceClient = movieServiceClient;
    }

    @CircuitBreaker(name = "movieService", fallbackMethod = "movieServiceUnavailable")
    public MovieSummary getMovieOrThrow(Long movieId) {
        try {
            return movieServiceClient.getMovie(movieId);
        } catch (FeignException.NotFound ex) {
            throw ApiException.notFound("Movie", movieId);
        }
    }

    @SuppressWarnings("unused")
    private MovieSummary movieServiceUnavailable(Long movieId, Throwable cause) {
        if (cause instanceof ApiException apiEx) {
            throw apiEx;
        }
        log.warn("Movie service circuit-breaker fallback triggered for movieId={}: {}",
                movieId, cause.getMessage());
        throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "MOVIE_SERVICE_UNAVAILABLE",
                "Movie service is currently unavailable; unable to validate movie " + movieId
        );
    }
}
