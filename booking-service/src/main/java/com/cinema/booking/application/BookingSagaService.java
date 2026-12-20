package com.cinema.booking.application;

import com.cinema.common.event.Events;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Coordinates payment saga events outside the transaction boundary so a PostgreSQL unique
 * constraint violation on {@code sold_seat} can roll back cleanly and trigger a fresh compensation
 * transaction ({@code BookingCancelled} + {@code RefundRequested}).
 */
@Service
public class BookingSagaService {

    private static final Logger log = LoggerFactory.getLogger(BookingSagaService.class);

    private final BookingSagaTxService txService;

    public BookingSagaService(BookingSagaTxService txService) {
        this.txService = txService;
    }

    public void handlePaymentSucceeded(UUID eventId, Events.PaymentSucceeded payload) {
        try {
            txService.confirmOrRequestRefund(eventId, payload);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Unique constraint conflict on sold_seat while confirming booking {} (payment {}): compensating with refund",
                    payload.bookingId(), payload.paymentId());
            txService.compensateSoldSeatConflict(eventId, payload);
        }
    }

    public void handlePaymentFailed(UUID eventId, Events.PaymentFailed payload) {
        txService.handlePaymentFailed(eventId, payload);
    }

    public void handlePaymentRefunded(UUID eventId, Events.PaymentRefunded payload) {
        txService.handlePaymentRefunded(eventId, payload);
    }
}
