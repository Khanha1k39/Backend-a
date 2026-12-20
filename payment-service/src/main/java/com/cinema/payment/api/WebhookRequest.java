package com.cinema.payment.api;

import java.util.UUID;

public record WebhookRequest(
        String transactionRef,
        UUID bookingId,
        String status,
        String reason) {
}
