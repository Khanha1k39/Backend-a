package com.cinema.notification.application;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.security.CurrentUser;
import com.cinema.notification.api.NotificationDto;
import com.cinema.notification.domain.Notification;
import com.cinema.notification.infrastructure.mail.EmailSender;
import com.cinema.notification.infrastructure.mail.EmailTemplateRenderer;
import com.cinema.notification.infrastructure.mail.QrCodeGenerator;
import com.cinema.notification.infrastructure.persistence.MongoInboxGuard;
import com.cinema.notification.infrastructure.persistence.NotificationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    public static final String TYPE_BOOKING_CONFIRMED = "BOOKING_CONFIRMED";
    public static final String TYPE_BOOKING_CANCELLED = "BOOKING_CANCELLED";
    public static final String TYPE_BOOKING_EXPIRED = "BOOKING_EXPIRED";
    public static final String TYPE_PAYMENT_REFUNDED = "PAYMENT_REFUNDED";

    private final NotificationRepository notificationRepository;
    private final MongoInboxGuard inboxGuard;
    private final EmailTemplateRenderer templateRenderer;
    private final QrCodeGenerator qrCodeGenerator;
    private final EmailSender emailSender;
    private final EventJson eventJson;
    private final MeterRegistry meterRegistry;

    public NotificationService(NotificationRepository notificationRepository,
                               MongoInboxGuard inboxGuard,
                               EmailTemplateRenderer templateRenderer,
                               QrCodeGenerator qrCodeGenerator,
                               EmailSender emailSender,
                               EventJson eventJson,
                               MeterRegistry meterRegistry) {
        this.notificationRepository = notificationRepository;
        this.inboxGuard = inboxGuard;
        this.templateRenderer = templateRenderer;
        this.qrCodeGenerator = qrCodeGenerator;
        this.emailSender = emailSender;
        this.eventJson = eventJson;
        this.meterRegistry = meterRegistry;
    }

    public List<NotificationDto> findForCurrentUser() {
        String userId = CurrentUser.id();
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(NotificationDto::from)
                .toList();
    }

    public void handleEvent(EventEnvelope envelope) {
        if (!isSupportedEventType(envelope.eventType())) {
            log.debug("Ignoring unrelated event type={} eventId={}", envelope.eventType(), envelope.eventId());
            return;
        }

        if (!inboxGuard.tryAcquire(envelope.eventId())) {
            log.debug("Duplicate notification event ignored eventId={} type={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }

        try {
            switch (envelope.eventType()) {
                case Topics.EventTypes.BOOKING_CONFIRMED ->
                        handleBookingConfirmed(eventJson.payload(envelope, Events.BookingConfirmed.class));
                case Topics.EventTypes.BOOKING_CANCELLED ->
                        handleBookingCancelled(eventJson.payload(envelope, Events.BookingCancelled.class));
                case Topics.EventTypes.BOOKING_EXPIRED ->
                        handleBookingExpired(eventJson.payload(envelope, Events.BookingExpired.class));
                case Topics.EventTypes.PAYMENT_REFUNDED ->
                        handlePaymentRefunded(eventJson.payload(envelope, Events.PaymentRefunded.class));
                default -> {
                    // unreachable due to isSupportedEventType
                }
            }
        } catch (RuntimeException ex) {
            // Release inbox reservation so @RetryableTopic can retry the event
            inboxGuard.release(envelope.eventId());
            throw ex;
        }
    }

    public void recordDeadLetterFailure(String rawMessage, String topic, String exceptionMessage) {
        String userId = "unknown";
        String email = null;
        String type = "UNKNOWN";
        String subject = "Notification delivery failed (" + topic + ")";

        try {
            EventEnvelope envelope = eventJson.read(rawMessage);
            type = normalizeNotificationType(envelope.eventType());
            subject = "Failed notification: " + type;
            JsonNode payload = envelope.payload();
            if (payload != null) {
                if (payload.hasNonNull("userId")) {
                    userId = payload.get("userId").asText();
                }
                if (payload.hasNonNull("userEmail")) {
                    email = payload.get("userEmail").asText();
                }
            }
        } catch (Exception parseEx) {
            log.warn("Could not parse DLT message payload from topic={}: {}", topic, parseEx.getMessage());
        }

        String errorText = (exceptionMessage == null || exceptionMessage.isBlank())
                ? "Exhausted retries on topic " + topic
                : exceptionMessage;

        Notification failed = Notification.failed(userId, email, type, subject, errorText);
        notificationRepository.save(failed);
        log.error("Stored FAILED notification id={} userId={} type={} topic={} error={}",
                failed.getId(), userId, type, topic, errorText);
    }

    private void handleBookingConfirmed(Events.BookingConfirmed event) {
        if (missingEmail(event.userEmail(), TYPE_BOOKING_CONFIRMED, event.bookingId())) {
            return;
        }
        String subject = "Your Ticket for " + event.movieTitle() + " (" + event.ticketCode() + ")";
        String html = templateRenderer.renderBookingConfirmed(event);
        byte[] qrPng = qrCodeGenerator.generatePng(event.ticketCode());

        emailSender.sendHtml(event.userEmail(), subject, html, qrPng);
        persistSent(event.userId(), event.userEmail(), TYPE_BOOKING_CONFIRMED, subject);
    }

    private void handleBookingCancelled(Events.BookingCancelled event) {
        if (missingEmail(event.userEmail(), TYPE_BOOKING_CANCELLED, event.bookingId())) {
            return;
        }
        String subject = "Booking Cancelled - " + event.bookingId();
        String html = templateRenderer.renderBookingCancelled(event);

        emailSender.sendHtml(event.userEmail(), subject, html, null);
        persistSent(event.userId(), event.userEmail(), TYPE_BOOKING_CANCELLED, subject);
    }

    private void handleBookingExpired(Events.BookingExpired event) {
        if (missingEmail(event.userEmail(), TYPE_BOOKING_EXPIRED, event.bookingId())) {
            return;
        }
        String subject = "Booking Hold Expired - " + event.bookingId();
        String html = templateRenderer.renderBookingExpired(event);

        emailSender.sendHtml(event.userEmail(), subject, html, null);
        persistSent(event.userId(), event.userEmail(), TYPE_BOOKING_EXPIRED, subject);
    }

    private void handlePaymentRefunded(Events.PaymentRefunded event) {
        if (missingEmail(event.userEmail(), TYPE_PAYMENT_REFUNDED, event.bookingId())) {
            return;
        }
        String subject = "Payment Refunded - Booking " + event.bookingId();
        String html = templateRenderer.renderPaymentRefunded(event);

        emailSender.sendHtml(event.userEmail(), subject, html, null);
        persistSent(event.userId(), event.userEmail(), TYPE_PAYMENT_REFUNDED, subject);
    }

    private void persistSent(String userId, String email, String type, String subject) {
        Notification saved = notificationRepository.save(Notification.sent(userId, email, type, subject));
        Counter.builder("notification_sent_total")
                .tag("type", type)
                .description("Total number of notifications sent")
                .register(meterRegistry)
                .increment();
        log.info("Sent notification id={} userId={} email={} type={}",
                saved.getId(), userId, email, type);
    }

    private boolean missingEmail(String email, String type, Object bookingId) {
        if (email == null || email.isBlank()) {
            log.warn("Skipping {} email for bookingId={} because userEmail is blank", type, bookingId);
            return true;
        }
        return false;
    }

    private boolean isSupportedEventType(String eventType) {
        return Topics.EventTypes.BOOKING_CONFIRMED.equals(eventType)
                || Topics.EventTypes.BOOKING_CANCELLED.equals(eventType)
                || Topics.EventTypes.BOOKING_EXPIRED.equals(eventType)
                || Topics.EventTypes.PAYMENT_REFUNDED.equals(eventType);
    }

    private String normalizeNotificationType(String eventType) {
        if (eventType == null) {
            return "UNKNOWN";
        }
        return switch (eventType) {
            case Topics.EventTypes.BOOKING_CONFIRMED -> TYPE_BOOKING_CONFIRMED;
            case Topics.EventTypes.BOOKING_CANCELLED -> TYPE_BOOKING_CANCELLED;
            case Topics.EventTypes.BOOKING_EXPIRED -> TYPE_BOOKING_EXPIRED;
            case Topics.EventTypes.PAYMENT_REFUNDED -> TYPE_PAYMENT_REFUNDED;
            default -> eventType.toUpperCase();
        };
    }
}
