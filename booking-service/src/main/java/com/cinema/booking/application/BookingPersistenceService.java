package com.cinema.booking.application;

import com.cinema.booking.config.BookingMetrics;
import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.redis.SeatUpdatePublisher;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.outbox.OutboxWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Isolated transactional boundary for persisting a new PENDING booking together with its
 * {@code BookingCreated} outbox event in a single ACID database transaction.
 */
@Service
public class BookingPersistenceService {

    private final BookingRepository bookingRepository;
    private final OutboxWriter outboxWriter;
    private final SeatUpdatePublisher seatUpdatePublisher;
    private final BookingMapper mapper;
    private final BookingMetrics metrics;
    private final BookingProperties properties;

    public BookingPersistenceService(
            BookingRepository bookingRepository,
            OutboxWriter outboxWriter,
            SeatUpdatePublisher seatUpdatePublisher,
            BookingMapper mapper,
            BookingMetrics metrics,
            BookingProperties properties) {
        this.bookingRepository = bookingRepository;
        this.outboxWriter = outboxWriter;
        this.seatUpdatePublisher = seatUpdatePublisher;
        this.mapper = mapper;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional
    public Booking persistPendingBooking(
            UUID bookingId,
            String userId,
            String userEmail,
            String username,
            ShowtimeLayout showtime,
            List<ShowtimeLayout.SeatLayout> selectedSeats,
            Instant now,
            Instant expiresAt) {
        Booking booking = Booking.createPending(
                bookingId,
                userId,
                userEmail,
                username,
                showtime,
                selectedSeats,
                properties.currency(),
                now,
                expiresAt);

        Booking saved = bookingRepository.saveAndFlush(booking);

        Events.BookingCreated event = new Events.BookingCreated(
                saved.getId(),
                saved.getUserId(),
                saved.getUserEmail(),
                saved.getUsername(),
                saved.getShowtimeId(),
                saved.getMovieTitle(),
                saved.getCinemaName(),
                saved.getHallName(),
                saved.getStartTime(),
                mapper.toSeatLines(saved.getSeats()),
                saved.getTotalAmount(),
                saved.getCurrency(),
                saved.getExpiresAt());

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.BOOKING_CREATED,
                saved.getId().toString(),
                event);

        List<String> seatCodes = saved.seatCodes();
        seatUpdatePublisher.publishAfterCommit(saved.getShowtimeId(), seatCodes, SeatStatus.HELD);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    metrics.recordCreated(seatCodes.size());
                }
            });
        } else {
            metrics.recordCreated(seatCodes.size());
        }

        return saved;
    }
}
