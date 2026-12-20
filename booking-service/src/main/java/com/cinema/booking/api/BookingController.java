package com.cinema.booking.api;

import com.cinema.booking.api.dto.BookingDto;
import com.cinema.booking.api.dto.BookingStatsDto;
import com.cinema.booking.api.dto.CreateBookingRequest;
import com.cinema.booking.api.dto.SeatMapResponse;
import com.cinema.booking.application.BookingService;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/bookings")
@Tag(name = "Bookings", description = "Seat maps, booking lifecycle, admin stats, and ticket check-in")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping("/showtimes/{showtimeId}/seats")
    @Operation(summary = "Get seat map with live availability (public)")
    public SeatMapResponse getSeatMap(@PathVariable Long showtimeId) {
        return bookingService.getSeatMap(showtimeId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new PENDING booking and atomically hold seats")
    public BookingDto createBooking(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Queue-Token", required = false) String queueToken,
            @Valid @RequestBody CreateBookingRequest request) {
        return bookingService.createBooking(
                request,
                idempotencyKey,
                queueToken,
                CurrentUser.id(),
                CurrentUser.email(),
                CurrentUser.username());
    }

    @GetMapping("/me")
    @Operation(summary = "List the authenticated user's bookings")
    public List<BookingDto> getMyBookings() {
        return bookingService.getMyBookings(CurrentUser.id());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a booking by ID (owner or STAFF/ADMIN)")
    public BookingDto getBooking(@PathVariable UUID id) {
        return bookingService.getBooking(id, CurrentUser.id(), CurrentUser.isStaffOrAdmin());
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a PENDING booking (owner only)")
    public BookingDto cancelBooking(@PathVariable UUID id) {
        return bookingService.cancelBooking(id, CurrentUser.id());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @Operation(summary = "List all bookings (STAFF/ADMIN, paged)")
    public Page<BookingDto> listBookings(
            @RequestParam(required = false) BookingStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return bookingService.listBookings(status, pageable);
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get booking counts by status and confirmed revenue (ADMIN)")
    public BookingStatsDto getStats() {
        return bookingService.getStats();
    }

    @PostMapping("/tickets/{ticketCode}/check-in")
    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @Operation(summary = "Check in a CONFIRMED booking by ticket code (STAFF/ADMIN)")
    public BookingDto checkIn(@PathVariable String ticketCode) {
        return bookingService.checkIn(ticketCode);
    }
}
