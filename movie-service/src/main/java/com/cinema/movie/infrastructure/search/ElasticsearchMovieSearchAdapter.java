package com.cinema.movie.infrastructure.search;

import com.cinema.movie.api.MovieDto;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "app.elasticsearch", name = "enabled", havingValue = "true")
public class ElasticsearchMovieSearchAdapter implements MovieSearchAdapter {

    private final MovieSearchRepository searchRepository;
    private final ElasticsearchOperations elasticsearchOperations;

    public ElasticsearchMovieSearchAdapter(MovieSearchRepository searchRepository,
                                           ElasticsearchOperations elasticsearchOperations) {
        this.searchRepository = searchRepository;
        this.elasticsearchOperations = elasticsearchOperations;
    }

    @Override
    public List<MovieDto> search(String query) {
        NativeQuery nativeQuery = NativeQuery.builder()
                .withQuery(q -> q.multiMatch(mm -> mm
                        .query(query)
                        .fields("title^3", "director^2", "genres^2", "cast^2", "description")
                        .fuzziness("AUTO")))
                .withPageable(PageRequest.of(0, 50))
                .build();

        return elasticsearchOperations.search(nativeQuery, MovieDocument.class)
                .getSearchHits()
                .stream()
                .map(SearchHit::getContent)
                .map(MovieDocument::toDto)
                .toList();
    }

    @Override
    public void index(MovieDto movie) {
        searchRepository.save(MovieDocument.from(movie));
    }

    @Override
    public void deleteById(Long id) {
        searchRepository.deleteById(String.valueOf(id));
    }

    @Override
    public void reindexAll(List<MovieDto> movies) {
        List<MovieDocument> docs = movies.stream().map(MovieDocument::from).toList();
        searchRepository.saveAll(docs);
    }
}
