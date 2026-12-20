package com.cinema.booking.application;

import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.infrastructure.redis.VirtualQueueStore;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Admits queued users into hot showtimes at {@code QUEUE_ADMIT_PER_SECOND} tokens/sec per showtime
 * under a ShedLock JDBC lock so admission rate stays exact across multiple replicas.
 */
@Component
public class QueueAdmitterJob {

    private static final Logger log = LoggerFactory.getLogger(QueueAdmitterJob.class);

    private final VirtualQueueStore queueStore;
    private final BookingProperties properties;

    public QueueAdmitterJob(VirtualQueueStore queueStore, BookingProperties properties) {
        this.queueStore = queueStore;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.booking.queue-admit-interval-ms:1000}")
    @SchedulerLock(name = "booking_queue_admitter", lockAtLeastFor = "PT0.5S", lockAtMostFor = "PT10S")
    public void admitScheduled() {
        admitOnce();
    }

    public int admitOnce() {
        Set<String> activeShowtimes = queueStore.activeShowtimeIds();
        if (activeShowtimes.isEmpty()) {
            return 0;
        }
        int ratePerSecond = Math.max(1, properties.queueAdmitPerSecond());
        int totalAdmitted = 0;
        for (String rawId : activeShowtimes) {
            try {
                long showtimeId = Long.parseLong(rawId);
                int admitted = queueStore.admitNextBatch(showtimeId, ratePerSecond);
                totalAdmitted += admitted;
                if (admitted > 0) {
                    log.debug("Admitted {} queue tokens for hot showtime {}", admitted, showtimeId);
                }
            } catch (Exception ex) {
                log.warn("Error admitting queue for showtime {}: {}", rawId, ex.getMessage());
            }
        }
        return totalAdmitted;
    }
}
