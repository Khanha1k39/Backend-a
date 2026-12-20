package com.cinema.movie.infrastructure.search;

import com.cinema.movie.api.MovieDto;
import com.cinema.movie.domain.MovieChangedEvent;
import com.cinema.movie.infrastructure.persistence.MovieRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * Keeps the Elasticsearch index consistent with PostgreSQL:
 * reindexes all seeded/existing movies on startup and applies writes strictly AFTER_COMMIT.
 */
@Component
@ConditionalOnBean(MovieSearchAdapter.class)
public class MovieIndexSyncListener {

    private static final Logger log = LoggerFactory.getLogger(MovieIndexSyncListener.class);

    private final MovieSearchAdapter searchAdapter;
    private final MovieRepository movieRepository;

    public MovieIndexSyncListener(MovieSearchAdapter searchAdapter, MovieRepository movieRepository) {
        this.searchAdapter = searchAdapter;
        this.movieRepository = movieRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional(readOnly = true)
    public void reindexOnStartup() {
        try {
            List<MovieDto> all = movieRepository.findAll().stream()
                    .map(MovieDto::from)
                    .toList();
            searchAdapter.reindexAll(all);
            log.info("Reindexed {} movies into Elasticsearch on startup", all.size());
        } catch (Exception ex) {
            log.warn("Startup Elasticsearch reindex failed; DB ILIKE fallback will be used until ES recovers: {}",
                    ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMovieChanged(MovieChangedEvent event) {
        try {
            switch (event.changeType()) {
                case UPSERT -> searchAdapter.index(event.snapshot());
                case DELETE -> searchAdapter.deleteById(event.movieId());
            }
        } catch (Exception ex) {
            log.warn("Elasticsearch sync failed after commit for movieId={} action={}: {}",
                    event.movieId(), event.changeType(), ex.getMessage());
        }
    }
}
