package com.cinema.cinema;

import com.cinema.cinema.api.CreateShowtimeRequest;
import com.cinema.cinema.application.ShowtimeService;
import com.cinema.cinema.infrastructure.client.MovieServiceClient;
import com.cinema.cinema.infrastructure.client.MovieSummary;
import com.cinema.grpc.showtime.v1.GetShowtimeRequest;
import com.cinema.grpc.showtime.v1.ShowtimeGrpcServiceGrpc;
import com.cinema.grpc.showtime.v1.ShowtimeReply;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.health.v1.HealthGrpc;
import io.grpc.inprocess.InProcessChannelBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class CinemaServiceIT {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("cinema_db")
            .withUsername("cinema")
            .withPassword("cinema");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MovieServiceClient movieServiceClient;

    @Test
    void seededCinemasHallsAndShowtimesAreServedPublicly() throws Exception {
        mockMvc.perform(get("/api/cinemas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].city").value("Hà Nội"))
                .andExpect(jsonPath("$[1].city").value("TP.HCM"));

        mockMvc.perform(get("/api/cinemas/1/halls"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].seatCount").value(75));

        String today = LocalDate.now(ShowtimeService.VIETNAM_ZONE).toString();
        String showtimesJson = mockMvc.perform(get("/api/showtimes").param("date", today))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(4))))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode arr = objectMapper.readTree(showtimesJson);
        long firstId = arr.get(0).get("id").asLong();

        mockMvc.perform(get("/api/showtimes/" + firstId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats", hasSize(75)));
    }

    @Test
    void adminCreateValidatesMovieChecksOverlapAndHandlesMovieServiceOutage() throws Exception {
        Instant futureStart = LocalDate.now(ShowtimeService.VIETNAM_ZONE)
                .plusDays(14)
                .atTime(15, 0)
                .atZone(ShowtimeService.VIETNAM_ZONE)
                .toInstant();

        when(movieServiceClient.getMovie(1L)).thenReturn(
                new MovieSummary(1L, "Mai", 131, "https://picsum.photos/seed/movie1/400/600", "NOW_SHOWING"));

        CreateShowtimeRequest req = new CreateShowtimeRequest(1L, 1L, futureStart, BigDecimal.valueOf(90_000), false);

        // Unauthorized without JWT -> 401
        mockMvc.perform(post("/api/showtimes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isUnauthorized());

        // Forbidden for USER -> 403
        mockMvc.perform(post("/api/showtimes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());

        // Created for ADMIN -> 201
        String createdJson = mockMvc.perform(post("/api/showtimes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movieTitle").value("Mai"))
                .andExpect(jsonPath("$.hot").value(false))
                .andReturn()
                .getResponse()
                .getContentAsString();

        long createdId = objectMapper.readTree(createdJson).get("id").asLong();

        // Overlapping showtime in same hall -> 409
        CreateShowtimeRequest overlapping = new CreateShowtimeRequest(
                1L, 1L, futureStart.plusSeconds(3600), BigDecimal.valueOf(90_000), false);
        mockMvc.perform(post("/api/showtimes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overlapping)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOWTIME_OVERLAP"));

        // PATCH hot flag -> 200
        mockMvc.perform(patch("/api/showtimes/" + createdId + "/hot")
                        .param("value", "true")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hot").value(true));

        // Movie service outage -> Resilience4j fallback returns 503 ProblemDetail
        when(movieServiceClient.getMovie(5L)).thenThrow(new RuntimeException("Connection refused"));
        CreateShowtimeRequest outageReq = new CreateShowtimeRequest(
                5L, 2L, futureStart, BigDecimal.valueOf(85_000), false);
        mockMvc.perform(post("/api/showtimes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(outageReq)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MOVIE_SERVICE_UNAVAILABLE"));
    }

    @Test
    void inProcessGrpcServerServesShowtimeAndHealthCheck() throws Exception {
        String showtimesJson = mockMvc.perform(get("/api/showtimes"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        long showtimeId = objectMapper.readTree(showtimesJson).get(0).get("id").asLong();

        ManagedChannel channel = InProcessChannelBuilder.forName("cinema-test")
                .directExecutor()
                .build();
        try {
            HealthCheckResponse health = HealthGrpc.newBlockingStub(channel)
                    .check(HealthCheckRequest.newBuilder().build());
            assertThat(health.getStatus()).isEqualTo(HealthCheckResponse.ServingStatus.SERVING);

            ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceBlockingStub stub =
                    ShowtimeGrpcServiceGrpc.newBlockingStub(channel);

            ShowtimeReply reply = stub.getShowtime(GetShowtimeRequest.newBuilder().setShowtimeId(showtimeId).build());
            assertThat(reply.getId()).isEqualTo(showtimeId);
            assertThat(reply.getSeatsList()).hasSize(75);
            assertThat(reply.getBasePrice()).matches("\\d+");

            assertThatThrownBy(() -> stub.getShowtime(GetShowtimeRequest.newBuilder().setShowtimeId(999_999L).build()))
                    .isInstanceOf(StatusRuntimeException.class)
                    .satisfies(ex -> assertThat(((StatusRuntimeException) ex).getStatus().getCode())
                            .isEqualTo(Status.Code.NOT_FOUND));
        } finally {
            channel.shutdownNow();
        }
    }
}
