package com.cinema.movie.infrastructure.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.cache")
public record MovieCacheProperties(
        @DefaultValue("10m") Duration movieTtl,
        @DefaultValue("5m") Duration listTtl,
        @DefaultValue("15m") Duration genresTtl,
        @DefaultValue("30s") Duration notFoundTtl,
        @DefaultValue("0.2") double jitterRatio
) {
}
