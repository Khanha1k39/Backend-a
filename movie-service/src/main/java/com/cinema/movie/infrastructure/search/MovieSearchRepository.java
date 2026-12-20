package com.cinema.movie.infrastructure.search;

import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

public interface MovieSearchRepository extends ElasticsearchRepository<MovieDocument, String> {
}
