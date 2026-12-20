package com.cinema.cinema.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "movie-service", url = "${app.movie-service.url}")
public interface MovieServiceClient {

    @GetMapping("/api/movies/{id}")
    MovieSummary getMovie(@PathVariable("id") Long id);
}
