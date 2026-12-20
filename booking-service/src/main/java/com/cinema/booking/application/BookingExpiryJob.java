package com.cinema.booking.application;

import com.cinema.booking.infrastructure.persistence.BookingRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Periodically expires overdue PENDING bookings under a ShedLock JDBC lock so only one replica
 * sweeps at a time. Each booking is expired in its own transaction with optimistic locking.
 */
@Component
public class BookingExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);
    private static final int BATCH_SIZE = 100;

    private final BookingRepository bookingRepository;
    private final BookingExpiryService expiryService;

    public BookingExpiryJob(BookingRepository bookingRepository, BookingExpiryService expiryService) {
        this.bookingRepository = bookingRepository;
        this.expiryService = expiryService;
    }

    @Scheduled(fixedDelayString = "${app.booking.expiry-poll-interval-ms:5000}")
    @SchedulerLock(name = "booking_expiry_job", lockAtLeastFor = "PT2S", lockAtMostFor = "PT30S")
    public void runScheduledExpiry() {
        int expired = expireDueBookings();
        if (expired > 0) {
            log.info("Expired {} overdue PENDING bookings", expired);
        }
    }

    public int expireDueBookings() {
        int totalExpired = 0;
        while (true) {
            List<UUID> dueIds = bookingRepository.findExpiredPendingIds(Instant.now(), PageRequest.of(0, BATCH_SIZE));
            if (dueIds.isEmpty()) {
                break;
            }
            int batchProgressed = 0;
            for (UUID bookingId : dueIds) {
                try {
                    if (expiryService.expireSingleBooking(bookingId)) {
                        totalExpired++;
                        batchProgressed++;
                    }
                } catch (OptimisticLockingFailureException ex) {
                    log.debug("Booking {} modified concurrently during expiry; skipping", bookingId);
                } catch (Exception ex) {
                    log.warn("Failed to expire booking {}: {}", bookingId, ex.getMessage());
                }
            }
            if (dueIds.size() < BATCH_SIZE || batchProgressed == 0) {
                break;
            }
        }
        return totalExpired;
    }
}
