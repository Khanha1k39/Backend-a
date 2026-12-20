package com.cinema.booking.application;

import com.cinema.booking.config.BookingMetrics;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.domain.SoldSeat;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.persistence.SoldSeatRepository;
import com.cinema.booking.infrastructure.redis.SeatHoldStore;
import com.cinema.booking.infrastructure.redis.SeatUpdateMessage;
import com.cinema.booking.infrastructure.redis.SeatUpdatePublisher;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.inbox.InboxAutoConfiguration.InboxGuard;
import com.cinema.common.outbox.OutboxWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional saga handlers invoked by {@link BookingSagaService}. Each handler uses
 * {@link InboxGuard} in the same database transaction as state updates and {@link OutboxWriter}
 * inserts for exactly-once side-effect semantics.
 */
@Service
public class BookingSagaTxService {

    private static final Logger log = LoggerFactory.getLogger(BookingSagaTxService.class);

    private final InboxGuard inboxGuard;
    private final BookingRepository bookingRepository;
    private final SoldSeatRepository soldSeatRepository;
    private final OutboxWriter outboxWriter;
    private final SeatHoldStore seatHoldStore;
    private final SeatUpdatePublisher seatUpdatePublisher;
    private final TicketCodeGenerator ticketCodeGenerator;
    private final BookingMapper mapper;
    private final BookingMetrics metrics;

    public BookingSagaTxService(
            InboxGuard inboxGuard,
            BookingRepository bookingRepository,
            SoldSeatRepository soldSeatRepository,
            OutboxWriter outboxWriter,
            SeatHoldStore seatHoldStore,
            SeatUpdatePublisher seatUpdatePublisher,
            TicketCodeGenerator ticketCodeGenerator,
            BookingMapper mapper,
            BookingMetrics metrics) {
        this.inboxGuard = inboxGuard;
        this.bookingRepository = bookingRepository;
        this.soldSeatRepository = soldSeatRepository;
        this.outboxWriter = outboxWriter;
        this.seatHoldStore = seatHoldStore;
        this.seatUpdatePublisher = seatUpdatePublisher;
        this.ticketCodeGenerator = ticketCodeGenerator;
        this.mapper = mapper;
        this.metrics = metrics;
    }

    @Transactional
    public void confirmOrRequestRefund(UUID eventId, Events.PaymentSucceeded payload) {
        if (!inboxGuard.markProcessed(eventId)) {
            log.debug("Duplicate PaymentSucceeded event {} ignored", eventId);
            return;
        }

        Optional<Booking> maybeBooking = bookingRepository.findWithSeatsById(payload.bookingId());
        if (maybeBooking.isEmpty()) {
            log.warn("PaymentSucceeded {} references unknown booking {}", eventId, payload.bookingId());
            return;
        }

        Booking booking = maybeBooking.get();
        Instant now = Instant.now();

        if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
            log.info("Late PaymentSucceeded {} for {} booking {}; requesting refund",
                    payload.paymentId(), booking.getStatus(), booking.getId());
            outboxWriter.write(
                    Topics.BOOKING_EVENTS,
                    Topics.EventTypes.REFUND_REQUESTED,
                    booking.getId().toString(),
                    new Events.RefundRequested(
                            booking.getId(),
                            payload.paymentId(),
                            "Late payment received for " + booking.getStatus() + " booking"));
            return;
        }

        if (booking.getStatus() == BookingStatus.CONFIRMED || booking.getStatus() == BookingStatus.CHECKED_IN) {
            if (!payload.paymentId().equals(booking.getPaymentId())) {
                log.warn("Duplicate different payment {} for already {} booking {}; requesting refund",
                        payload.paymentId(), booking.getStatus(), booking.getId());
                outboxWriter.write(
                        Topics.BOOKING_EVENTS,
                        Topics.EventTypes.REFUND_REQUESTED,
                        booking.getId().toString(),
                        new Events.RefundRequested(
                                booking.getId(),
                                payload.paymentId(),
                                "Duplicate payment for already confirmed booking"));
            }
            return;
        }

        // PENDING -> CONFIRMED: insert sold_seat first (DB UNIQUE constraint is the final defense).
        List<String> seatCodes = booking.seatCodes();
        List<SoldSeat> soldSeats = seatCodes.stream()
                .map(code -> new SoldSeat(booking.getShowtimeId(), code, booking.getId(), now))
                .toList();
        soldSeatRepository.saveAll(soldSeats);
        soldSeatRepository.flush();

        String ticketCode = ticketCodeGenerator.generate();
        booking.confirm(payload.paymentId(), ticketCode, now);
        Booking saved = bookingRepository.saveAndFlush(booking);

        Events.BookingConfirmed confirmedEvent = new Events.BookingConfirmed(
                saved.getId(),
                saved.getPaymentId(),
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
                saved.getTicketCode());

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.BOOKING_CONFIRMED,
                saved.getId().toString(),
                confirmedEvent);

        Long showtimeId = saved.getShowtimeId();
        UUID bookingId = saved.getId();
        runAfterCommit(() -> {
            seatHoldStore.confirmSeats(showtimeId, seatCodes, bookingId);
            seatUpdatePublisher.publishNow(new SeatUpdateMessage(showtimeId, seatCodes, SeatStatus.SOLD));
            metrics.recordConfirmed(seatCodes.size());
        });
    }

    /**
     * Compensation executed in a fresh transaction when {@code sold_seat} UNIQUE constraint rejects
     * confirmation: cancels the booking, emits {@code BookingCancelled} and {@code RefundRequested}.
     */
    @Transactional
    public void compensateSoldSeatConflict(UUID eventId, Events.PaymentSucceeded payload) {
        if (!inboxGuard.markProcessed(eventId)) {
            return;
        }
        Optional<Booking> maybeBooking = bookingRepository.findWithSeatsById(payload.bookingId());
        if (maybeBooking.isEmpty()) {
            return;
        }
        Booking booking = maybeBooking.get();
        if (booking.getStatus() == BookingStatus.PENDING) {
            booking.cancelWithPayment(payload.paymentId(), Instant.now());
            bookingRepository.saveAndFlush(booking);

            outboxWriter.write(
                    Topics.BOOKING_EVENTS,
                    Topics.EventTypes.BOOKING_CANCELLED,
                    booking.getId().toString(),
                    new Events.BookingCancelled(
                            booking.getId(),
                            booking.getUserId(),
                            booking.getUserEmail(),
                            "Seat already sold"));
        }

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.REFUND_REQUESTED,
                booking.getId().toString(),
                new Events.RefundRequested(booking.getId(), payload.paymentId(), "Seat already sold"));

        Long showtimeId = booking.getShowtimeId();
        UUID bookingId = booking.getId();
        List<String> allBookingSeats = booking.seatCodes();
        Set<String> alreadySold = new HashSet<>(soldSeatRepository.findSeatCodesByShowtimeId(showtimeId));
        List<String> seatsToMarkAvailable = allBookingSeats.stream()
                .filter(code -> !alreadySold.contains(code))
                .toList();

        runAfterCommit(() -> {
            seatHoldStore.releaseSeats(showtimeId, allBookingSeats, bookingId);
            if (!seatsToMarkAvailable.isEmpty()) {
                seatUpdatePublisher.publishNow(
                        new SeatUpdateMessage(showtimeId, seatsToMarkAvailable, SeatStatus.AVAILABLE));
            }
            metrics.recordCancelled(allBookingSeats.size());
        });
    }

    @Transactional
    public void handlePaymentFailed(UUID eventId, Events.PaymentFailed payload) {
        if (!inboxGuard.markProcessed(eventId)) {
            log.debug("Duplicate PaymentFailed event {} ignored", eventId);
            return;
        }
        Optional<Booking> maybeBooking = bookingRepository.findWithSeatsById(payload.bookingId());
        if (maybeBooking.isEmpty()) {
            log.warn("PaymentFailed {} references unknown booking {}", eventId, payload.bookingId());
            return;
        }
        Booking booking = maybeBooking.get();
        if (booking.getStatus() != BookingStatus.PENDING) {
            log.debug("Ignoring PaymentFailed for booking {} in status {}", booking.getId(), booking.getStatus());
            return;
        }

        String reason = (payload.reason() == null || payload.reason().isBlank())
                ? "Payment failed"
                : payload.reason();

        booking.cancelWithPayment(payload.paymentId(), Instant.now());
        Booking saved = bookingRepository.saveAndFlush(booking);

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.BOOKING_CANCELLED,
                saved.getId().toString(),
                new Events.BookingCancelled(saved.getId(), saved.getUserId(), saved.getUserEmail(), reason));

        Long showtimeId = saved.getShowtimeId();
        UUID bookingId = saved.getId();
        List<String> seatCodes = saved.seatCodes();
        runAfterCommit(() -> {
            seatHoldStore.releaseSeats(showtimeId, seatCodes, bookingId);
            seatUpdatePublisher.publishNow(new SeatUpdateMessage(showtimeId, seatCodes, SeatStatus.AVAILABLE));
            metrics.recordCancelled(seatCodes.size());
        });
    }

    @Transactional
    public void handlePaymentRefunded(UUID eventId, Events.PaymentRefunded payload) {
        if (!inboxGuard.markProcessed(eventId)) {
            return;
        }
        log.info("Recorded PaymentRefunded for booking {} payment {} amount {} {}",
                payload.bookingId(), payload.paymentId(), payload.amount(), payload.currency());
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
