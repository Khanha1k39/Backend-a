package com.cinema.payment.infrastructure.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Persists processed webhook {@code transaction_ref} values inside the webhook transaction so
 * duplicate provider deliveries are ignored atomically without dirtying the Hibernate session.
 */
@Repository
public class WebhookEventRepository {

    private static final String INSERT_SQL = """
            INSERT INTO webhook_event (transaction_ref, booking_id, status, received_at)
            VALUES (?, ?, ?, now())
            ON CONFLICT (transaction_ref) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public WebhookEventRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Returns {@code true} if this {@code transactionRef} has not been recorded before. */
    public boolean recordIfAbsent(String transactionRef, UUID bookingId, String status) {
        int inserted = jdbcTemplate.update(INSERT_SQL, transactionRef, bookingId, status);
        return inserted == 1;
    }
}
