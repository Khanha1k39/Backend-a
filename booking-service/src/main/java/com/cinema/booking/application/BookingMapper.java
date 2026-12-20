package com.cinema.booking.application;

import com.cinema.booking.api.dto.BookingDto;
import com.cinema.booking.api.dto.BookingSeatDto;
import com.cinema.booking.api.dto.ShowtimeDto;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingSeat;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.common.event.Events;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class BookingMapper {

    public BookingDto toDto(Booking booking) {
        List<BookingSeatDto> seatDtos = booking.getSeats().stream()
                .map(s -> new BookingSeatDto(s.getSeatCode(), s.getSeatType(), s.getPrice()))
                .toList();
        return new BookingDto(
                booking.getId(),
                booking.getUserId(),
                booking.getShowtimeId(),
                booking.getMovieTitle(),
                booking.getCinemaName(),
                booking.getHallName(),
                booking.getStartTime(),
                seatDtos,
                booking.getTotalAmount(),
                booking.getCurrency(),
                booking.getStatus(),
                booking.getExpiresAt(),
                booking.getTicketCode(),
                booking.getCreatedAt());
    }

    public ShowtimeDto toShowtimeDto(ShowtimeLayout layout) {
        return new ShowtimeDto(
                layout.id(),
                layout.movieId(),
                layout.movieTitle(),
                layout.posterUrl(),
                layout.cinemaId(),
                layout.cinemaName(),
                layout.hallId(),
                layout.hallName(),
                layout.startTime(),
                layout.endTime(),
                layout.basePrice(),
                layout.hot());
    }

    public List<Events.SeatLine> toSeatLines(List<BookingSeat> seats) {
        return seats.stream()
                .map(s -> new Events.SeatLine(s.getSeatCode(), s.getSeatType(), s.getPrice()))
                .toList();
    }
}
