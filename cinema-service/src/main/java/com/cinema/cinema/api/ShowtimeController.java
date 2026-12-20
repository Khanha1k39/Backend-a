package com.cinema.cinema.api;

import com.cinema.cinema.application.ShowtimeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/showtimes")
@Tag(name = "Showtimes", description = "Showtime schedules, seat layouts, and admin management")
public class ShowtimeController {

    private final ShowtimeService showtimeService;

    public ShowtimeController(ShowtimeService showtimeService) {
        this.showtimeService = showtimeService;
    }

    @GetMapping
    @Operation(summary = "Search showtimes by movie, cinema, and date (Asia/Ho_Chi_Minh)")
    public List<ShowtimeDto> search(
            @RequestParam(required = false) Long movieId,
            @RequestParam(required = false) Long cinemaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return showtimeService.search(movieId, cinemaId, date);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get showtime details with full seat map and computed prices")
    public ShowtimeDetailDto getById(@PathVariable Long id) {
        return showtimeService.getShowtimeDetail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a new showtime (ADMIN)")
    public ShowtimeDto create(@Valid @RequestBody CreateShowtimeRequest request) {
        return showtimeService.create(request);
    }

    @PatchMapping("/{id}/hot")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Toggle hot showtime flag for virtual queue enforcement (ADMIN)")
    public ShowtimeDto updateHotFlag(@PathVariable Long id, @RequestParam("value") boolean value) {
        return showtimeService.updateHotFlag(id, value);
    }
}
