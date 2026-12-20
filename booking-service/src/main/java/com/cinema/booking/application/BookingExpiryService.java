package com.cinema.booking.application;

import com.cinema.booking.config.BookingMetrics;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.redis.SeatHoldStore;
import com.cinema.booking.infrastructure.redis.SeatUpdateMessage;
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
import java.util.Optional;
import java.util.UUID;

/**
 * Expires a single PENDING booking inside its own transaction with JPA optimistic locking
 * ({@code @Version}) so a concurrent payment confirmation and expiry cannot both succeed.
 */
@Service
public class BookingExpiryService {

    private final BookingRepository bookingRepository;
    private final OutboxWriter outboxWriter;
    private final SeatHoldStore seatHoldStore;
    private final SeatUpdatePublisher seatUpdatePublisher;
    private final BookingMetrics metrics;

    public BookingExpiryService(
            BookingRepository bookingRepository,
            OutboxWriter outboxWriter,
            SeatHoldStore seatHoldStore,
            SeatUpdatePublisher seatUpdatePublisher,
            BookingMetrics metrics) {
        this.bookingRepository = bookingRepository;
        this.outboxWriter = outboxWriter;
        this.seatHoldStore = seatHoldStore;
        this.seatUpdatePublisher = seatUpdatePublisher;
        this.metrics = metrics;
    }

    @Transactional
    public boolean expireSingleBooking(UUID bookingId) {
        Optional<Booking> maybeBooking = bookingRepository.findWithSeatsById(bookingId);
        if (maybeBooking.isEmpty()) {
            return false;
        }
        Booking booking = maybeBooking.get();
        Instant now = Instant.now();
        if (booking.getStatus() != BookingStatus.PENDING || !booking.getExpiresAt().isBefore(now)) {
            return false;
        }

        booking.expire(now);
        Booking saved = bookingRepository.saveAndFlush(booking);

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.BOOKING_EXPIRED,
                saved.getId().toString(),
                new Events.BookingExpired(saved.getId(), saved.getUserId(), saved.getUserEmail()));

        Long showtimeId = saved.getShowtimeId();
        List<String> seatCodes = saved.seatCodes();
        UUID id = saved.getId();

        Runnable afterCommit = () -> {
            seatHoldStore.releaseSeats(showtimeId, seatCodes, id);
            seatUpdatePublisher.publishNow(new SeatUpdateMessage(showtimeId, seatCodes, SeatStatus.AVAILABLE));
            metrics.recordExpired(seatCodes.size());
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    afterCommit.run();
                }
            });
        } else {
            afterCommit.run();
        }
        return true;
    }
}
