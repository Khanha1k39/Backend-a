package com.cinema.notification.infrastructure.kafka;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Topics;
import com.cinema.notification.application.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

/**
 * Consumes booking and payment integration events using non-blocking retry topics
 * ({@code @RetryableTopic}, 3 attempts with exponential backoff) and persists a FAILED
 * notification in MongoDB if all attempts exhaust into the DLT.
 */
@Component
public class NotificationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventConsumer.class);

    private final EventJson eventJson;
    private final NotificationService notificationService;

    public NotificationEventConsumer(EventJson eventJson, NotificationService notificationService) {
        this.eventJson = eventJson;
        this.notificationService = notificationService;
    }

    @RetryableTopic(
            attempts = "${app.notification.retry.attempts:3}",
            backoff = @Backoff(
                    delayExpression = "${app.notification.retry.delay-ms:1000}",
                    multiplierExpression = "${app.notification.retry.multiplier:2.0}",
                    maxDelayExpression = "${app.notification.retry.max-delay-ms:10000}"
            ),
            dltTopicSuffix = Topics.DLT_SUFFIX,
            autoCreateTopics = "true",
            numPartitions = "${app.kafka.partitions:3}",
            replicationFactor = "${app.kafka.replicas:1}",
            exclude = {IllegalArgumentException.class}
    )
    @KafkaListener(topics = {Topics.BOOKING_EVENTS, Topics.PAYMENT_EVENTS}, groupId = "notification-service")
    public void onEvent(String message) {
        EventEnvelope envelope = eventJson.read(message);
        log.debug("Consumed notification event eventId={} type={} aggregateId={}",
                envelope.eventId(), envelope.eventType(), envelope.aggregateId());
        notificationService.handleEvent(envelope);
    }

    @DltHandler
    public void onDlt(
            String message,
            @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
            @Header(name = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String exceptionMessage) {
        log.error("Notification event routed to DLT topic={} error={}", topic, exceptionMessage);
        notificationService.recordDeadLetterFailure(message, topic, exceptionMessage);
    }
}
