package com.cinema.common.outbox;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;

/**
 * Transactional Outbox writer: stores the event in {@code outbox_event} in the SAME database
 * transaction as the business change. {@link OutboxRelay} publishes it to Kafka afterwards.
 */
public class OutboxWriter {

    private static final String INSERT_SQL = """
            INSERT INTO outbox_event (id, aggregate_id, event_type, topic, payload, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final EventJson eventJson;

    public OutboxWriter(JdbcTemplate jdbcTemplate, EventJson eventJson) {
        this.jdbcTemplate = jdbcTemplate;
        this.eventJson = eventJson;
    }

    /**
     * Must be called inside an active transaction (enforced) so that the event is committed
     * atomically with the state change that produced it.
     */
    public EventEnvelope write(String topic, String eventType, String aggregateId, Object payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("OutboxWriter.write must be called inside a transaction");
        }
        EventEnvelope envelope = eventJson.envelope(eventType, aggregateId, payload);
        jdbcTemplate.update(INSERT_SQL,
                envelope.eventId(),
                aggregateId,
                eventType,
                topic,
                eventJson.write(envelope),
                Timestamp.from(envelope.occurredAt()));
        return envelope;
    }
}
