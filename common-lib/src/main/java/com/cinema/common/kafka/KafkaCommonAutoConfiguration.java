package com.cinema.common.kafka;

import com.cinema.common.event.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

/**
 * Shared Kafka setup: topic creation and a default error handler that retries with exponential
 * back-off and then publishes the failed record to {@code <topic>.DLT}.
 */
@AutoConfiguration(after = KafkaAutoConfiguration.class)
@ConditionalOnClass(KafkaTemplate.class)
public class KafkaCommonAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(KafkaCommonAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    @ConditionalOnBean(KafkaTemplate.class)
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(500);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(5000);
        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            log.error("Sending record to DLT topic={} key={} cause={}", record.topic(), record.key(), ex.getMessage());
            recoverer.accept(record, ex);
        }, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }

    @Bean
    @ConditionalOnBean(KafkaAdmin.class)
    @ConditionalOnProperty(prefix = "app.kafka", name = "create-topics", havingValue = "true", matchIfMissing = true)
    public KafkaAdmin.NewTopics cinemaTopics(
            @org.springframework.beans.factory.annotation.Value("${app.kafka.partitions:3}") int partitions,
            @org.springframework.beans.factory.annotation.Value("${app.kafka.replicas:1}") short replicas) {
        return new KafkaAdmin.NewTopics(
                topic(Topics.BOOKING_EVENTS, partitions, replicas),
                topic(Topics.BOOKING_EVENTS + Topics.DLT_SUFFIX, partitions, replicas),
                topic(Topics.PAYMENT_EVENTS, partitions, replicas),
                topic(Topics.PAYMENT_EVENTS + Topics.DLT_SUFFIX, partitions, replicas));
    }

    private static NewTopic topic(String name, int partitions, short replicas) {
        return TopicBuilder.name(name).partitions(partitions).replicas(replicas).build();
    }
}
