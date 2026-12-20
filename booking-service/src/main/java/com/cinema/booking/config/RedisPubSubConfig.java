package com.cinema.booking.config;

import com.cinema.booking.infrastructure.redis.SeatUpdateSubscriber;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Subscribes every booking-service replica to the Redis Pub/Sub {@code seat-updates} channel so
 * STOMP seat updates fan out across all replicas.
 */
@Configuration
public class RedisPubSubConfig {

    public static final String SEAT_UPDATES_CHANNEL = "seat-updates";

    @Bean
    public ChannelTopic seatUpdatesTopic() {
        return new ChannelTopic(SEAT_UPDATES_CHANNEL);
    }

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            SeatUpdateSubscriber seatUpdateSubscriber,
            ChannelTopic seatUpdatesTopic) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(seatUpdateSubscriber, seatUpdatesTopic);
        return container;
    }
}
