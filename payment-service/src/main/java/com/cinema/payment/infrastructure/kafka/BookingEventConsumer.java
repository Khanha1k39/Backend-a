package com.cinema.payment.infrastructure.kafka;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Topics;
import com.cinema.payment.application.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class BookingEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(BookingEventConsumer.class);

    private final EventJson eventJson;
    private final PaymentService paymentService;

    public BookingEventConsumer(EventJson eventJson, PaymentService paymentService) {
        this.eventJson = eventJson;
        this.paymentService = paymentService;
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = "payment-service")
    public void onBookingEvent(String message) {
        EventEnvelope envelope = eventJson.read(message);
        log.debug("Consumed booking event eventId={} type={} aggregateId={}",
                envelope.eventId(), envelope.eventType(), envelope.aggregateId());
        paymentService.handleBookingEvent(envelope);
    }
}
