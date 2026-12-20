package com.cinema.common.event;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Envelope for every integration event published to Kafka.
 * Serialized as a JSON string; the Kafka record key is {@link #aggregateId()}.
 */
public record EventEnvelope(
        UUID eventId,
        String eventType,
        String aggregateId,
        Instant occurredAt,
        JsonNode payload) {

    public static EventEnvelope of(String eventType, String aggregateId, JsonNode payload) {
        return new EventEnvelope(UUID.randomUUID(), eventType, aggregateId, Instant.now(), payload);
    }
}
