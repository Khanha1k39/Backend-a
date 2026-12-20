package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.config.WebSocketConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Receives seat-change fan-out events from Redis Pub/Sub {@code seat-updates} and forwards them to
 * locally connected STOMP clients on {@code /topic/showtimes/{showtimeId}/seats}.
 */
@Component
public class SeatUpdateSubscriber implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(SeatUpdateSubscriber.class);

    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;

    public SeatUpdateSubscriber(ObjectMapper objectMapper, SimpMessagingTemplate messagingTemplate) {
        this.objectMapper = objectMapper;
        this.messagingTemplate = messagingTemplate;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            SeatUpdateMessage update = objectMapper.readValue(body, SeatUpdateMessage.class);
            String destination = WebSocketConfig.SEAT_TOPIC_PREFIX + update.showtimeId() + "/seats";
            messagingTemplate.convertAndSend(destination, update);
        } catch (Exception e) {
            log.warn("Failed to relay seat update from Redis pub/sub: {}", e.getMessage());
        }
    }
}
