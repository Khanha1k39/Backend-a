package com.cinema.cinema.api;

import com.cinema.cinema.application.CinemaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/cinemas")
@Tag(name = "Cinemas", description = "Cinema locations and screening halls")
public class CinemaController {

    private final CinemaService cinemaService;

    public CinemaController(CinemaService cinemaService) {
        this.cinemaService = cinemaService;
    }

    @GetMapping
    @Operation(summary = "List all cinemas")
    public List<CinemaDto> listCinemas() {
        return cinemaService.listCinemas();
    }

    @GetMapping("/{id}/halls")
    @Operation(summary = "List halls for a cinema")
    public List<HallDto> listHalls(@PathVariable Long id) {
        return cinemaService.listHallsByCinema(id);
    }
}
