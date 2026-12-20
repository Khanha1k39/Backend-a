package com.cinema.payment.infrastructure.provider;

import java.math.BigDecimal;
import java.util.UUID;

public record ProviderPaymentRequest(
        UUID paymentId,
        UUID bookingId,
        String transactionRef,
        BigDecimal amount,
        String currency,
        String method,
        String simulate) {
}
