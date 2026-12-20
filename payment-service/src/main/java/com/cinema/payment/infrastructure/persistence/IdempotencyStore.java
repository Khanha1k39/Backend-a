package com.cinema.payment.infrastructure.persistence;

import java.util.Optional;

/** Persistence port for idempotency keys, enabling race-free reservation and clean unit testing. */
public interface IdempotencyStore {

    record StoredRecord(String key, String userId, String requestHash, String responseBody, Integer statusCode) {
        public boolean isCompleted() {
            return statusCode != null && responseBody != null;
        }
    }

    /** Attempts to reserve a new in-progress slot in an independent transaction; returns true if acquired. */
    boolean tryReserve(String key, String userId, String requestHash);

    Optional<StoredRecord> find(String key, String userId);

    /** Stores the final HTTP status and serialized response body (called inside the business transaction). */
    void complete(String key, String userId, int statusCode, String responseBody);

    /** Deletes an in-progress reservation in an independent transaction if execution fails. */
    void delete(String key, String userId);
}
