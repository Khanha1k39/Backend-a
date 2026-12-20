package com.cinema.movie.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

@Configuration
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class WebConfig {

    @Bean
    public OpenAPI movieServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Movie Service API")
                        .version("0.1.0")
                        .description("Movie catalog, search, and admin management endpoints"));
    }
}
