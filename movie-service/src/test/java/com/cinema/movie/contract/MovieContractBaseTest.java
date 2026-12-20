package com.cinema.movie.contract;

import com.cinema.common.web.ApiException;
import com.cinema.common.web.GlobalExceptionHandler;
import com.cinema.movie.api.MovieController;
import com.cinema.movie.api.MovieDto;
import com.cinema.movie.application.MovieService;
import com.cinema.movie.domain.MovieStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.when;

/**
 * Base class for Spring Cloud Contract generated verifier tests.
 * Uses standalone MockMvc + mocked MovieService so contract verification runs in milliseconds.
 */
public abstract class MovieContractBaseTest {

    @BeforeEach
    void setUp() {
        MovieService movieService = Mockito.mock(MovieService.class);

        when(movieService.getById(1L)).thenReturn(new MovieDto(
                1L,
                "Mai",
                "Câu chuyện tình cảm sâu lắng về Mai tại Sài Gòn.",
                131,
                List.of("Drama", "Romance"),
                "Trấn Thành",
                List.of("Phương Anh Đào", "Tuấn Trần"),
                LocalDate.of(2024, 2, 10),
                "https://picsum.photos/seed/movie1/400/600",
                "https://www.youtube.com/watch?v=mai-trailer",
                8.6,
                "T18",
                MovieStatus.NOW_SHOWING
        ));
        when(movieService.getById(999L)).thenThrow(ApiException.notFound("Movie", 999L));

        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);

        RestAssuredMockMvc.standaloneSetup(
                MockMvcBuilders.standaloneSetup(new MovieController(movieService))
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
        );
    }
}
