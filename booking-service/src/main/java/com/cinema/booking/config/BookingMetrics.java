package com.cinema.booking.config;

import com.cinema.booking.infrastructure.persistence.BookingRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Custom Micrometer metrics for booking-service as defined in SPEC §10.
 */
@Component
public class BookingMetrics {

    private static final Logger log = LoggerFactory.getLogger(BookingMetrics.class);

    private final Counter createdCounter;
    private final Counter confirmedCounter;
    private final Counter expiredCounter;
    private final Counter cancelledCounter;
    private final Counter seatConflictCounter;
    private final AtomicLong heldSeats = new AtomicLong(0);
    private final BookingRepository bookingRepository;

    public BookingMetrics(MeterRegistry meterRegistry, BookingRepository bookingRepository) {
        this.bookingRepository = bookingRepository;
        this.createdCounter = Counter.builder("booking_created_total")
                .description("Total number of bookings created")
                .register(meterRegistry);
        this.confirmedCounter = Counter.builder("booking_confirmed_total")
                .description("Total number of bookings confirmed")
                .register(meterRegistry);
        this.expiredCounter = Counter.builder("booking_expired_total")
                .description("Total number of bookings expired")
                .register(meterRegistry);
        this.cancelledCounter = Counter.builder("booking_cancelled_total")
                .description("Total number of bookings cancelled")
                .register(meterRegistry);
        this.seatConflictCounter = Counter.builder("booking_seat_conflict_total")
                .description("Total number of booking attempts rejected due to seat conflict")
                .register(meterRegistry);
        Gauge.builder("booking_seats_held", heldSeats, AtomicLong::get)
                .description("Approximate number of seats currently held in PENDING bookings")
                .register(meterRegistry);
    }

    public void recordCreated(int seatCount) {
        createdCounter.increment();
        heldSeats.addAndGet(seatCount);
    }

    public void recordConfirmed(int seatCount) {
        confirmedCounter.increment();
        decrementHeldSeats(seatCount);
    }

    public void recordExpired(int seatCount) {
        expiredCounter.increment();
        decrementHeldSeats(seatCount);
    }

    public void recordCancelled(int seatCount) {
        cancelledCounter.increment();
        decrementHeldSeats(seatCount);
    }

    public void recordSeatConflict() {
        seatConflictCounter.increment();
    }

    public long currentHeldSeats() {
        return heldSeats.get();
    }

    private void decrementHeldSeats(int seatCount) {
        heldSeats.updateAndGet(current -> Math.max(0, current - seatCount));
    }

    /** Reconciles the local gauge against Postgres so multi-replica counts stay accurate. */
    @Scheduled(fixedDelayString = "${app.booking.metrics-refresh-ms:5000}")
    public void refreshHeldSeatsGauge() {
        try {
            long count = bookingRepository.countActiveHeldSeats(Instant.now());
            heldSeats.set(count);
        } catch (Exception e) {
            log.debug("Unable to refresh held seats gauge: {}", e.getMessage());
        }
    }
}
