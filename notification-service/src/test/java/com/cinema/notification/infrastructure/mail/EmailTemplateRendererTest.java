package com.cinema.notification.infrastructure.mail;

import com.cinema.common.event.Events;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateRendererTest {

    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        renderer = new EmailTemplateRenderer(engine);
    }

    @Test
    void rendersBookingConfirmedWithHoChiMinhTimeSeatsAndQrCid() {
        // 2026-06-15T12:30:00Z == 19:30 in Asia/Ho_Chi_Minh (UTC+7)
        Events.BookingConfirmed event = new Events.BookingConfirmed(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "user-1",
                "user1@cinema.local",
                "user1",
                42L,
                "Interstellar IMAX",
                "CGV Landmark 81",
                "IMAX Hall 1",
                Instant.parse("2026-06-15T12:30:00Z"),
                List.of(
                        new Events.SeatLine("D5", "VIP", new BigDecimal("135000")),
                        new Events.SeatLine("D6", "VIP", new BigDecimal("135000"))),
                new BigDecimal("270000"),
                "VND",
                "TKT-998877");

        String html = renderer.renderBookingConfirmed(event);

        assertThat(html)
                .contains("Interstellar IMAX")
                .contains("CGV Landmark 81")
                .contains("IMAX Hall 1")
                .contains("15/06/2026 at 19:30 (GMT+7)")
                .contains("D5, D6")
                .contains("270,000 VND")
                .contains("TKT-998877")
                .contains("cid:qrCode");
    }

    @Test
    void rendersCancelledExpiredAndRefundedTemplates() {
        UUID bookingId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();

        String cancelled = renderer.renderBookingCancelled(
                new Events.BookingCancelled(bookingId, "u1", "u1@cinema.local", "Payment declined"));
        assertThat(cancelled).contains(bookingId.toString()).contains("Payment declined");

        String expired = renderer.renderBookingExpired(
                new Events.BookingExpired(bookingId, "u1", "u1@cinema.local"));
        assertThat(expired).contains(bookingId.toString()).contains("expired");

        String refunded = renderer.renderPaymentRefunded(
                new Events.PaymentRefunded(bookingId, paymentId, "u1", "u1@cinema.local", new BigDecimal("180000"), "VND"));
        assertThat(refunded).contains(bookingId.toString()).contains("180,000 VND");
    }
}
