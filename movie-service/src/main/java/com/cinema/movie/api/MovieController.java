package com.cinema.movie.api;

import com.cinema.movie.application.MovieService;
import com.cinema.movie.domain.MovieStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/movies")
@Tag(name = "Movies", description = "Movie catalog and search endpoints")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping
    @Operation(summary = "List movies with optional status and genre filters")
    public Page<MovieDto> list(
            @RequestParam(required = false) MovieStatus status,
            @RequestParam(required = false) String genre,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return movieService.list(status, genre, page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get movie details by ID")
    public MovieDto getById(@PathVariable Long id) {
        return movieService.getById(id);
    }

    @GetMapping("/search")
    @Operation(summary = "Search movies via Elasticsearch with PostgreSQL ILIKE fallback")
    public List<MovieDto> search(@RequestParam(name = "q", required = false, defaultValue = "") String query) {
        return movieService.search(query);
    }

    @GetMapping("/genres")
    @Operation(summary = "List all available movie genres")
    public List<String> genres() {
        return movieService.getGenres();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a new movie (ADMIN)")
    public MovieDto create(@Valid @RequestBody MovieRequest request) {
        return movieService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update an existing movie (ADMIN)")
    public MovieDto update(@PathVariable Long id, @Valid @RequestBody MovieRequest request) {
        return movieService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete a movie (ADMIN)")
    public void delete(@PathVariable Long id) {
        movieService.delete(id);
    }
}
