package com.cinema.notification.infrastructure.persistence;

import com.cinema.notification.domain.ProcessedEvent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * MongoDB-backed idempotency guard for Kafka consumers (replaces JDBC InboxGuard since
 * notification-service has no relational database).
 */
@Component
public class MongoInboxGuard {

    private final MongoTemplate mongoTemplate;

    public MongoInboxGuard(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Atomically reserves {@code eventId} in {@code processed_events}.
     * Returns {@code false} if the event was already processed or is currently being processed.
     */
    public boolean tryAcquire(UUID eventId) {
        try {
            mongoTemplate.insert(new ProcessedEvent(eventId, Instant.now()));
            return true;
        } catch (DuplicateKeyException ex) {
            return false;
        }
    }

    /** Releases {@code eventId} if processing fails so {@code @RetryableTopic} can retry it. */
    public void release(UUID eventId) {
        mongoTemplate.remove(Query.query(Criteria.where("_id").is(eventId)), ProcessedEvent.class);
    }
}
