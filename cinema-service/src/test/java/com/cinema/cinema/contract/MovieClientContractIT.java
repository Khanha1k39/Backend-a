package com.cinema.cinema.contract;

import com.cinema.cinema.infrastructure.client.MovieCatalogGateway;
import com.cinema.cinema.infrastructure.client.MovieServiceClient;
import com.cinema.cinema.infrastructure.client.MovieSummary;
import com.cinema.common.web.ApiException;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.stubrunner.spring.AutoConfigureStubRunner;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spring Cloud Contract CONSUMER verification: boots WireMock stubs produced by {@code movie-service}
 * (LOCAL mode) and verifies {@link MovieServiceClient} + {@link MovieCatalogGateway} against the producer contract.
 */
@SpringBootTest(
        classes = MovieClientContractIT.ContractClientTestConfig.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "app.movie-service.url=http://localhost:18081",
                "stubrunner.cloud.enabled=false"
        }
)
@AutoConfigureStubRunner(
        ids = "com.cinema:movie-service:+:stubs:18081",
        stubsMode = StubRunnerProperties.StubsMode.LOCAL
)
class MovieClientContractIT {

    @Configuration
    @EnableFeignClients(clients = MovieServiceClient.class)
    @Import(MovieCatalogGateway.class)
    @ImportAutoConfiguration({
            JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            FeignAutoConfiguration.class,
            AopAutoConfiguration.class,
            CircuitBreakerAutoConfiguration.class
    })
    static class ContractClientTestConfig {
    }

    @Autowired
    private MovieCatalogGateway movieCatalogGateway;

    @Test
    void fetchesExistingMovieMatchingProducerContract() {
        MovieSummary movie = movieCatalogGateway.getMovieOrThrow(1L);

        assertThat(movie.id()).isEqualTo(1L);
        assertThat(movie.title()).isEqualTo("Mai");
        assertThat(movie.durationMinutes()).isEqualTo(131);
        assertThat(movie.posterUrl()).isEqualTo("https://picsum.photos/seed/movie1/400/600");
        assertThat(movie.status()).isEqualTo("NOW_SHOWING");
    }

    @Test
    void mapsProducer404ContractToApiNotFoundWithoutTrippingCircuitBreaker() {
        assertThatThrownBy(() -> movieCatalogGateway.getMovieOrThrow(999L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("NOT_FOUND");
                });
    }
}
