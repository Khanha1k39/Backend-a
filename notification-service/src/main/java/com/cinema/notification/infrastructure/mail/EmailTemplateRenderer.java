package com.cinema.notification.infrastructure.mail;

import com.cinema.common.event.Events;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Renders Thymeleaf HTML email bodies with Asia/Ho_Chi_Minh showtime formatting. */
@Component
public class EmailTemplateRenderer {

    public static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final DateTimeFormatter SHOWTIME_FORMATTER = DateTimeFormatter
            .ofPattern("EEEE, dd/MM/yyyy 'at' HH:mm '(GMT+7)'", Locale.ENGLISH)
            .withZone(VIETNAM_ZONE);

    private final TemplateEngine templateEngine;

    public EmailTemplateRenderer(TemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    public String renderBookingConfirmed(Events.BookingConfirmed event) {
        Context ctx = new Context(Locale.ENGLISH);
        ctx.setVariable("username", displayName(event.username(), event.userEmail()));
        ctx.setVariable("bookingId", event.bookingId().toString());
        ctx.setVariable("movieTitle", event.movieTitle());
        ctx.setVariable("cinemaName", event.cinemaName());
        ctx.setVariable("hallName", event.hallName());
        ctx.setVariable("showtimeFormatted", formatShowtime(event.startTime()));
        ctx.setVariable("seats", event.seats() != null ? event.seats() : List.of());
        ctx.setVariable("seatCodes", event.seats() == null ? "" :
                String.join(", ", event.seats().stream().map(Events.SeatLine::code).toList()));
        ctx.setVariable("totalFormatted", formatMoney(event.totalAmount(), event.currency()));
        ctx.setVariable("ticketCode", event.ticketCode());
        return templateEngine.process("booking-confirmed", ctx);
    }

    public String renderBookingCancelled(Events.BookingCancelled event) {
        Context ctx = new Context(Locale.ENGLISH);
        ctx.setVariable("bookingId", event.bookingId().toString());
        ctx.setVariable("reason", (event.reason() == null || event.reason().isBlank())
                ? "Cancelled by request or payment failure"
                : event.reason());
        return templateEngine.process("booking-cancelled", ctx);
    }

    public String renderBookingExpired(Events.BookingExpired event) {
        Context ctx = new Context(Locale.ENGLISH);
        ctx.setVariable("bookingId", event.bookingId().toString());
        return templateEngine.process("booking-expired", ctx);
    }

    public String renderPaymentRefunded(Events.PaymentRefunded event) {
        Context ctx = new Context(Locale.ENGLISH);
        ctx.setVariable("bookingId", event.bookingId().toString());
        ctx.setVariable("paymentId", event.paymentId() != null ? event.paymentId().toString() : "N/A");
        ctx.setVariable("amountFormatted", formatMoney(event.amount(), event.currency()));
        return templateEngine.process("payment-refunded", ctx);
    }

    public String formatShowtime(Instant startTime) {
        if (startTime == null) {
            return "TBD";
        }
        return SHOWTIME_FORMATTER.format(startTime);
    }

    public String formatMoney(BigDecimal amount, String currency) {
        String curr = (currency == null || currency.isBlank()) ? "VND" : currency;
        if (amount == null) {
            return "0 " + curr;
        }
        NumberFormat fmt = NumberFormat.getNumberInstance(Locale.US);
        fmt.setMaximumFractionDigits("VND".equalsIgnoreCase(curr) ? 0 : 2);
        return fmt.format(amount) + " " + curr;
    }

    private String displayName(String username, String email) {
        if (username != null && !username.isBlank()) {
            return username;
        }
        return email != null ? email : "Guest";
    }
}
