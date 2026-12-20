package com.cinema.cinema.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI cinemaServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Cinema Service API")
                        .version("0.1.0")
                        .description("Cinemas, halls, seats, and showtimes management endpoints"));
    }
}
