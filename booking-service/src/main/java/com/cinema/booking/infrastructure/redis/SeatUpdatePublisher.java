package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.config.RedisPubSubConfig;
import com.cinema.booking.domain.SeatStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/**
 * Publishes seat status changes to Redis Pub/Sub {@code seat-updates} strictly AFTER the enclosing
 * database transaction commits so subscribers never observe uncommitted or rolled-back state.
 */
@Component
public class SeatUpdatePublisher {

    private static final Logger log = LoggerFactory.getLogger(SeatUpdatePublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public SeatUpdatePublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public void publishAfterCommit(Long showtimeId, List<String> seatCodes, SeatStatus status) {
        if (seatCodes == null || seatCodes.isEmpty()) {
            return;
        }
        SeatUpdateMessage message = new SeatUpdateMessage(showtimeId, List.copyOf(seatCodes), status);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishNow(message);
                }
            });
        } else {
            publishNow(message);
        }
    }

    public void publishNow(SeatUpdateMessage message) {
        try {
            String json = objectMapper.writeValueAsString(message);
            redisTemplate.convertAndSend(RedisPubSubConfig.SEAT_UPDATES_CHANNEL, json);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize seat update message {}: {}", message, e.getMessage());
        } catch (Exception e) {
            log.warn("Failed to publish seat update to Redis pub/sub: {}", e.getMessage());
        }
    }
}
