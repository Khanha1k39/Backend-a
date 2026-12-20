package com.cinema.common.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Polls {@code outbox_event} and publishes unpublished rows to Kafka.
 * <p>
 * {@code FOR UPDATE SKIP LOCKED} lets several replicas run the relay concurrently without
 * publishing the same row twice in parallel. Delivery is at-least-once, so consumers are idempotent.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final String SELECT_BATCH = """
            SELECT id, aggregate_id, topic, payload
              FROM outbox_event
             WHERE published_at IS NULL
             ORDER BY created_at
             LIMIT ?
             FOR UPDATE SKIP LOCKED
            """;

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final OutboxProperties properties;
    private final AtomicLong pending = new AtomicLong();

    public OutboxRelay(JdbcTemplate jdbcTemplate,
                       KafkaTemplate<String, String> kafkaTemplate,
                       TransactionTemplate transactionTemplate,
                       OutboxProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:500}")
    public void relay() {
        try {
            Integer published = transactionTemplate.execute(status -> publishBatch());
            if (published != null && published > 0) {
                log.debug("Outbox relay published {} events", published);
            }
        } catch (Exception e) {
            log.warn("Outbox relay failed, will retry: {}", e.getMessage());
        }
    }

    private int publishBatch() {
        List<OutboxRow> rows = jdbcTemplate.query(SELECT_BATCH,
                (rs, i) -> new OutboxRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("aggregate_id"),
                        rs.getString("topic"),
                        rs.getString("payload")),
                properties.batchSize());
        for (OutboxRow row : rows) {
            try {
                kafkaTemplate.send(row.topic(), row.aggregateId(), row.payload())
                        .get(properties.sendTimeoutMs(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while publishing outbox event", e);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to publish outbox event " + row.id(), e);
            }
            jdbcTemplate.update("UPDATE outbox_event SET published_at = now() WHERE id = ?", row.id());
        }
        return rows.size();
    }

    @Scheduled(fixedDelayString = "${app.outbox.metrics-interval-ms:5000}")
    public void refreshPendingCount() {
        try {
            Long count = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM outbox_event WHERE published_at IS NULL", Long.class);
            pending.set(count == null ? 0 : count);
        } catch (Exception e) {
            log.debug("Cannot count pending outbox events: {}", e.getMessage());
        }
    }

    /** Removes published events older than the retention period. */
    @Scheduled(cron = "${app.outbox.cleanup-cron:0 0 3 * * *}")
    public void cleanup() {
        int deleted = jdbcTemplate.update(
                "DELETE FROM outbox_event WHERE published_at IS NOT NULL AND published_at < now() - make_interval(days => ?)",
                properties.retentionDays());
        log.info("Outbox cleanup removed {} events", deleted);
    }

    public long pendingCount() {
        return pending.get();
    }

    private record OutboxRow(UUID id, String aggregateId, String topic, String payload) {
    }
}
