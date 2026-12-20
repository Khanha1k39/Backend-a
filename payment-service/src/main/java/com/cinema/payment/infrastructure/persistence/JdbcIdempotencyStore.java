package com.cinema.payment.infrastructure.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link IdempotencyStore} backed by PostgreSQL {@code idempotency_key}.
 * Reservation and cleanup run in {@code REQUIRES_NEW} transactions so concurrent callers immediately
 * observe an in-progress slot (returning 409) and failed requests release the key cleanly.
 */
@Repository
public class JdbcIdempotencyStore implements IdempotencyStore {

    private static final String INSERT_SQL = """
            INSERT INTO idempotency_key (key, user_id, request_hash, response_body, status_code, created_at)
            VALUES (?, ?, ?, NULL, NULL, now())
            ON CONFLICT (key, user_id) DO NOTHING
            """;

    private static final String SELECT_SQL = """
            SELECT key, user_id, request_hash, response_body, status_code
              FROM idempotency_key
             WHERE key = ? AND user_id = ?
            """;

    private static final String UPDATE_SQL = """
            UPDATE idempotency_key
               SET status_code = ?, response_body = ?
             WHERE key = ? AND user_id = ?
            """;

    private static final String DELETE_SQL = """
            DELETE FROM idempotency_key
             WHERE key = ? AND user_id = ? AND status_code IS NULL
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate requiresNewTx;

    public JdbcIdempotencyStore(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public boolean tryReserve(String key, String userId, String requestHash) {
        Boolean inserted = requiresNewTx.execute(status ->
                jdbcTemplate.update(INSERT_SQL, key, userId, requestHash) == 1);
        return Boolean.TRUE.equals(inserted);
    }

    @Override
    public Optional<StoredRecord> find(String key, String userId) {
        return requiresNewTx.execute(status -> {
            List<StoredRecord> rows = jdbcTemplate.query(SELECT_SQL, (rs, rowNum) -> new StoredRecord(
                    rs.getString("key"),
                    rs.getString("user_id"),
                    rs.getString("request_hash"),
                    rs.getString("response_body"),
                    rs.getObject("status_code", Integer.class)
            ), key, userId);
            return rows.stream().findFirst();
        });
    }

    @Override
    public void complete(String key, String userId, int statusCode, String responseBody) {
        jdbcTemplate.update(UPDATE_SQL, statusCode, responseBody, key, userId);
    }

    @Override
    public void delete(String key, String userId) {
        requiresNewTx.executeWithoutResult(status -> jdbcTemplate.update(DELETE_SQL, key, userId));
    }
}
