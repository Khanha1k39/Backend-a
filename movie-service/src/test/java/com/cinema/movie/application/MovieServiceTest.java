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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovieServiceTest {

    @Mock
    private MovieRepository movieRepository;
    @Mock
    private MovieCacheService cacheService;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private MovieSearchAdapter searchAdapter;

    private MovieService movieService;

    @BeforeEach
    void setUp() {
        movieService = new MovieService(movieRepository, cacheService, eventPublisher, Optional.of(searchAdapter));
    }

    @Test
    void getByIdReturnsCachedMovieWhenFound() {
        MovieDto dto = sampleDto(1L);
        when(cacheService.loadMovieById(1L)).thenReturn(MovieCacheEntry.of(dto));

        assertThat(movieService.getById(1L)).isEqualTo(dto);
    }

    @Test
    void getByIdThrowsNotFoundWhenNegativeCacheEntryReturned() {
        when(cacheService.loadMovieById(999L)).thenReturn(MovieCacheEntry.notFound());

        assertThatThrownBy(() -> movieService.getById(999L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void searchUsesElasticsearchWhenAvailable() {
        List<MovieDto> expected = List.of(sampleDto(1L));
        when(searchAdapter.search("Mai")).thenReturn(expected);

        List<MovieDto> results = movieService.search("  Mai  ");

        assertThat(results).isEqualTo(expected);
        verifyNoInteractions(movieRepository);
    }

    @Test
    void searchFallsBackToDbIlikeWhenElasticsearchFails() {
        when(searchAdapter.search("Dune")).thenThrow(new RuntimeException("ES connection refused"));
        when(movieRepository.searchByKeyword("Dune")).thenReturn(List.of(sampleEntity(4L, "Dune")));

        List<MovieDto> results = movieService.search("Dune");

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().title()).isEqualTo("Dune");
        verify(movieRepository).searchByKeyword("Dune");
    }

    @Test
    void searchUsesDbIlikeWhenElasticsearchDisabled() {
        MovieService serviceWithoutEs = new MovieService(
                movieRepository, cacheService, eventPublisher, Optional.empty());
        when(movieRepository.searchByKeyword("Mai")).thenReturn(List.of(sampleEntity(1L, "Mai")));

        List<MovieDto> results = serviceWithoutEs.search("Mai");

        assertThat(results).hasSize(1);
        verify(movieRepository).searchByKeyword("Mai");
    }

    @Test
    void createSavesEvictsCacheAndPublishesUpsertEvent() {
        MovieRequest req = sampleRequest("New Movie");
        Movie saved = sampleEntity(11L, "New Movie");
        when(movieRepository.save(any(Movie.class))).thenReturn(saved);

        MovieDto result = movieService.create(req);

        assertThat(result.id()).isEqualTo(11L);
        verify(cacheService).evictMovieAndLists(11L);
        ArgumentCaptor<MovieChangedEvent> captor = ArgumentCaptor.forClass(MovieChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().movieId()).isEqualTo(11L);
        assertThat(captor.getValue().changeType()).isEqualTo(MovieChangedEvent.ChangeType.UPSERT);
    }

    @Test
    void deleteRemovesMovieEvictsCacheAndPublishesDeleteEvent() {
        Movie existing = sampleEntity(5L, "Exhuma");
        when(movieRepository.findById(5L)).thenReturn(Optional.of(existing));

        movieService.delete(5L);

        verify(movieRepository).delete(existing);
        verify(cacheService).evictMovieAndLists(5L);
        ArgumentCaptor<MovieChangedEvent> captor = ArgumentCaptor.forClass(MovieChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().changeType()).isEqualTo(MovieChangedEvent.ChangeType.DELETE);
    }

    private MovieDto sampleDto(Long id) {
        return new MovieDto(id, "Mai", "Desc", 131, List.of("Drama"), "Trấn Thành",
                List.of("Phương Anh Đào"), LocalDate.of(2024, 2, 10),
                "https://picsum.photos/seed/movie1/400/600", null, 8.6, "T18", MovieStatus.NOW_SHOWING);
    }

    private Movie sampleEntity(Long id, String title) {
        return Movie.builder()
                .id(id)
                .title(title)
                .description("Desc")
                .durationMinutes(120)
                .genres(new LinkedHashSet<>(List.of("Drama")))
                .director("Director")
                .cast(new ArrayList<>(List.of("Actor A")))
                .releaseDate(LocalDate.of(2024, 5, 1))
                .posterUrl("https://picsum.photos/seed/movie" + id + "/400/600")
                .rating(8.0)
                .ageRating("T13")
                .status(MovieStatus.NOW_SHOWING)
                .build();
    }

    private MovieRequest sampleRequest(String title) {
        return new MovieRequest(title, "Description", 120, List.of("Drama"), "Director",
                List.of("Actor A"), LocalDate.of(2025, 1, 1),
                "https://picsum.photos/seed/new/400/600", null, 8.0, "T13", MovieStatus.COMING_SOON);
    }
}
