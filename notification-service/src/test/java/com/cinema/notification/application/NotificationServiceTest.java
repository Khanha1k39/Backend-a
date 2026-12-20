package com.cinema.notification.application;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.notification.domain.Notification;
import com.cinema.notification.domain.NotificationStatus;
import com.cinema.notification.infrastructure.mail.EmailSender;
import com.cinema.notification.infrastructure.mail.EmailTemplateRenderer;
import com.cinema.notification.infrastructure.mail.QrCodeGenerator;
import com.cinema.notification.infrastructure.persistence.MongoInboxGuard;
import com.cinema.notification.infrastructure.persistence.NotificationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private MongoInboxGuard inboxGuard;
    @Mock
    private EmailTemplateRenderer templateRenderer;
    @Mock
    private QrCodeGenerator qrCodeGenerator;
    @Mock
    private EmailSender emailSender;

    private EventJson eventJson;
    private SimpleMeterRegistry meterRegistry;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        eventJson = new EventJson(mapper);
        meterRegistry = new SimpleMeterRegistry();
        service = new NotificationService(
                notificationRepository,
                inboxGuard,
                templateRenderer,
                qrCodeGenerator,
                emailSender,
                eventJson,
                meterRegistry);
    }

    @Test
    void bookingConfirmedSendsHtmlEmailWithQrPersistsNotificationAndIncrementsMetric() {
        UUID bookingId = UUID.randomUUID();
        Events.BookingConfirmed payload = new Events.BookingConfirmed(
                bookingId, UUID.randomUUID(), "user-1", "user1@cinema.local", "user1",
                1L, "Dune: Part Two", "CGV Vincom", "Hall 1", Instant.now(),
                List.of(new Events.SeatLine("A5", "STANDARD", new BigDecimal("90000"))),
                new BigDecimal("90000"), "VND", "TKT-ABC123");
        EventEnvelope envelope = eventJson.envelope(Topics.EventTypes.BOOKING_CONFIRMED, bookingId.toString(), payload);

        byte[] fakeQr = new byte[]{1, 2, 3};
        when(inboxGuard.tryAcquire(envelope.eventId())).thenReturn(true);
        when(templateRenderer.renderBookingConfirmed(any(Events.BookingConfirmed.class))).thenReturn("<html>ticket</html>");
        when(qrCodeGenerator.generatePng("TKT-ABC123")).thenReturn(fakeQr);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        service.handleEvent(envelope);

        verify(emailSender).sendHtml(eq("user1@cinema.local"), anyString(), eq("<html>ticket</html>"), eq(fakeQr));

        ArgumentCaptor<Notification> savedCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(savedCaptor.getValue().getType()).isEqualTo(NotificationService.TYPE_BOOKING_CONFIRMED);
        assertThat(meterRegistry.get("notification_sent_total").tag("type", "BOOKING_CONFIRMED").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void duplicateEventIsIgnoredByMongoInboxGuard() {
        Events.BookingExpired payload = new Events.BookingExpired(UUID.randomUUID(), "user-1", "user1@cinema.local");
        EventEnvelope envelope = eventJson.envelope(Topics.EventTypes.BOOKING_EXPIRED, payload.bookingId().toString(), payload);

        when(inboxGuard.tryAcquire(envelope.eventId())).thenReturn(false);

        service.handleEvent(envelope);

        verify(emailSender, never()).sendHtml(anyString(), anyString(), anyString(), any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void mailFailureReleasesInboxReservationSoRetryableTopicCanRetry() {
        Events.BookingCancelled payload = new Events.BookingCancelled(
                UUID.randomUUID(), "user-1", "user1@cinema.local", "User cancelled");
        EventEnvelope envelope = eventJson.envelope(Topics.EventTypes.BOOKING_CANCELLED, payload.bookingId().toString(), payload);

        when(inboxGuard.tryAcquire(envelope.eventId())).thenReturn(true);
        when(templateRenderer.renderBookingCancelled(payload)).thenReturn("<html>cancelled</html>");
        doThrow(new MailSendException("SMTP down"))
                .when(emailSender).sendHtml(eq("user1@cinema.local"), anyString(), eq("<html>cancelled</html>"), isNull());

        assertThatThrownBy(() -> service.handleEvent(envelope))
                .isInstanceOf(MailSendException.class);

        verify(inboxGuard).release(envelope.eventId());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void recordDeadLetterFailurePersistsFailedNotification() {
        Events.PaymentRefunded payload = new Events.PaymentRefunded(
                UUID.randomUUID(), UUID.randomUUID(), "user-9", "user9@cinema.local", new BigDecimal("90000"), "VND");
        EventEnvelope envelope = eventJson.envelope(Topics.EventTypes.PAYMENT_REFUNDED, payload.bookingId().toString(), payload);
        String raw = eventJson.write(envelope);

        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        service.recordDeadLetterFailure(raw, "payment.events.DLT", "SMTP connection refused");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification failed = captor.getValue();
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(failed.getUserId()).isEqualTo("user-9");
        assertThat(failed.getEmail()).isEqualTo("user9@cinema.local");
        assertThat(failed.getType()).isEqualTo(NotificationService.TYPE_PAYMENT_REFUNDED);
        assertThat(failed.getError()).isEqualTo("SMTP connection refused");
    }
}
