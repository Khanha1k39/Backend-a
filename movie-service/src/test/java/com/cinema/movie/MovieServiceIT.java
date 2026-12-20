package com.cinema.movie;

import com.cinema.movie.api.MovieRequest;
import com.cinema.movie.domain.MovieStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class MovieServiceIT {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("movie_db")
            .withUsername("movie")
            .withPassword("movie");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    void seededCatalogIsAccessiblePubliclyAndFiltered() throws Exception {
        mockMvc.perform(get("/api/movies").param("status", "NOW_SHOWING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(7)))
                .andExpect(jsonPath("$.page.totalElements").value(7));

        mockMvc.perform(get("/api/movies").param("status", "COMING_SOON"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)));

        mockMvc.perform(get("/api/movies/genres"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("Drama")))
                .andExpect(jsonPath("$", hasItem("Sci-Fi")));
    }

    @Test
    void getByIdCachesHitAndNegativeMissInRedis() throws Exception {
        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.title").value("Mai"));

        assertThat(redisTemplate.hasKey("cinema:movie:movieById::1")).isTrue();

        mockMvc.perform(get("/api/movies/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(redisTemplate.hasKey("cinema:movie:movieById::9999")).isTrue();
    }

    @Test
    void searchFallsBackToPostgresIlikeWhenElasticsearchDisabled() throws Exception {
        mockMvc.perform(get("/api/movies/search").param("q", "Dune"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[0].id").value(4));
    }

    @Test
    void adminCrudRequiresAdminRoleAndEvictsCache() throws Exception {
        MovieRequest createReq = new MovieRequest(
                "Bộ Tứ Báo Thủ",
                "Phim hài gia đình mùa Tết.",
                122,
                List.of("Comedy", "Drama"),
                "Trấn Thành",
                List.of("Lê Giang", "Uyển Ân"),
                LocalDate.of(2025, 1, 29),
                "https://picsum.photos/seed/movie11/400/600",
                "https://www.youtube.com/watch?v=demo",
                8.1,
                "T16",
                MovieStatus.COMING_SOON
        );

        // Unauthenticated -> 401
        mockMvc.perform(post("/api/movies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isUnauthorized());

        // USER role -> 403
        mockMvc.perform(post("/api/movies")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isForbidden());

        // ADMIN create -> 201
        String createdJson = mockMvc.perform(post("/api/movies")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(greaterThanOrEqualTo(11)))
                .andExpect(jsonPath("$.title").value("Bộ Tứ Báo Thủ"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        Long createdId = objectMapper.readTree(createdJson).get("id").asLong();

        // Populate cache for created movie
        mockMvc.perform(get("/api/movies/" + createdId))
                .andExpect(status().isOk());
        assertThat(redisTemplate.hasKey("cinema:movie:movieById::" + createdId)).isTrue();

        // ADMIN update -> 200 and evicts cache
        MovieRequest updateReq = new MovieRequest(
                "Bộ Tứ Báo Thủ (Updated)",
                createReq.description(),
                125,
                createReq.genres(),
                createReq.director(),
                createReq.cast(),
                createReq.releaseDate(),
                createReq.posterUrl(),
                createReq.trailerUrl(),
                8.4,
                createReq.ageRating(),
                MovieStatus.NOW_SHOWING
        );

        mockMvc.perform(put("/api/movies/" + createdId)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Bộ Tứ Báo Thủ (Updated)"));

        assertThat(redisTemplate.hasKey("cinema:movie:movieById::" + createdId)).isFalse();

        // ADMIN delete -> 204
        mockMvc.perform(delete("/api/movies/" + createdId)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/movies/" + createdId))
                .andExpect(status().isNotFound());
    }
}
