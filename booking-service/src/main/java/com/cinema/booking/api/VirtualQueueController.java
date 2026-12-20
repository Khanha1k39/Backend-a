package com.cinema.booking.api;

import com.cinema.booking.api.dto.QueueJoinResponse;
import com.cinema.booking.api.dto.QueueStatusResponse;
import com.cinema.booking.application.VirtualQueueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings/queue")
@Tag(name = "Virtual Queue", description = "Waiting room for hot showtimes")
public class VirtualQueueController {

    private final VirtualQueueService virtualQueueService;

    public VirtualQueueController(VirtualQueueService virtualQueueService) {
        this.virtualQueueService = virtualQueueService;
    }

    @PostMapping("/{showtimeId}/join")
    @Operation(summary = "Join the virtual waiting room for a hot showtime")
    public QueueJoinResponse join(@PathVariable Long showtimeId) {
        return virtualQueueService.join(showtimeId);
    }

    @GetMapping("/{showtimeId}/status")
    @Operation(summary = "Poll admission status and estimated wait time for a queue token")
    public QueueStatusResponse status(
            @PathVariable Long showtimeId,
            @RequestParam String token) {
        return virtualQueueService.status(showtimeId, token);
    }
}
