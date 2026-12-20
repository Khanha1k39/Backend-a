package com.cinema.movie.infrastructure.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Map;

@Configuration
@EnableCaching
@EnableConfigurationProperties(MovieCacheProperties.class)
public class MovieCacheConfig implements CachingConfigurer {

    public static final String MOVIE_BY_ID_CACHE = "movieById";
    public static final String MOVIE_LIST_CACHE = "movieList";
    public static final String MOVIE_GENRES_CACHE = "movieGenres";

    private static final Logger log = LoggerFactory.getLogger(MovieCacheConfig.class);

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, MovieCacheProperties props) {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        RedisCacheConfiguration defaultConfig = baseConfig(props.movieTtl(), props);
        Map<String, RedisCacheConfiguration> perCacheConfigs = Map.of(
                MOVIE_BY_ID_CACHE, typedConfig(props.movieTtl(), props, mapper, MovieCacheEntry.class),
                MOVIE_LIST_CACHE, typedConfig(props.listTtl(), props, mapper, CachedMoviePage.class),
                MOVIE_GENRES_CACHE, typedConfig(props.genresTtl(), props, mapper, CachedGenres.class)
        );

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaultConfig)
                .withInitialCacheConfigurations(perCacheConfigs)
                .build();
    }

    private RedisCacheConfiguration baseConfig(Duration ttl, MovieCacheProperties props) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("cinema:movie:")
                .entryTtl(new JitteredTtlFunction(ttl, props.notFoundTtl(), props.jitterRatio()))
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()))
                .disableCachingNullValues();
    }

    private <T> RedisCacheConfiguration typedConfig(Duration ttl,
                                                    MovieCacheProperties props,
                                                    ObjectMapper mapper,
                                                    Class<T> valueType) {
        Jackson2JsonRedisSerializer<T> serializer = new Jackson2JsonRedisSerializer<>(mapper, valueType);
        return baseConfig(ttl, props)
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(serializer));
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("Redis GET failed for cache={} key={}; falling back to database: {}",
                        cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("Redis PUT failed for cache={} key={}: {}",
                        cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                log.warn("Redis EVICT failed for cache={} key={}: {}",
                        cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("Redis CLEAR failed for cache={}: {}", cache.getName(), exception.getMessage());
            }
        };
    }
}
