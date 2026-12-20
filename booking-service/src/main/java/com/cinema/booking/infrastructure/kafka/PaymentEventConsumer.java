package com.cinema.booking.infrastructure.kafka;

import com.cinema.booking.application.BookingSagaService;
import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final EventJson eventJson;
    private final BookingSagaService sagaService;

    public PaymentEventConsumer(EventJson eventJson, BookingSagaService sagaService) {
        this.eventJson = eventJson;
        this.sagaService = sagaService;
    }

    @KafkaListener(topics = Topics.PAYMENT_EVENTS, groupId = "${spring.kafka.consumer.group-id:booking-service}")
    public void onPaymentEvent(String message) {
        EventEnvelope envelope = eventJson.read(message);
        switch (envelope.eventType()) {
            case Topics.EventTypes.PAYMENT_SUCCEEDED -> {
                Events.PaymentSucceeded payload = eventJson.payload(envelope, Events.PaymentSucceeded.class);
                sagaService.handlePaymentSucceeded(envelope.eventId(), payload);
            }
            case Topics.EventTypes.PAYMENT_FAILED -> {
                Events.PaymentFailed payload = eventJson.payload(envelope, Events.PaymentFailed.class);
                sagaService.handlePaymentFailed(envelope.eventId(), payload);
            }
            case Topics.EventTypes.PAYMENT_REFUNDED -> {
                Events.PaymentRefunded payload = eventJson.payload(envelope, Events.PaymentRefunded.class);
                sagaService.handlePaymentRefunded(envelope.eventId(), payload);
            }
            default -> log.debug("Ignoring unrecognized payment event type={}", envelope.eventType());
        }
    }
}
