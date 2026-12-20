package com.cinema.payment.api;

import com.cinema.payment.domain.Payment;
import com.cinema.payment.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentDto(
        UUID id,
        UUID bookingId,
        String userId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String provider,
        String transactionRef,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {

    public static PaymentDto from(Payment payment) {
        return new PaymentDto(
                payment.getId(),
                payment.getBookingId(),
                payment.getUserId(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getStatus(),
                payment.getProvider(),
                payment.getTransactionRef(),
                payment.getFailureReason(),
                payment.getCreatedAt(),
                payment.getUpdatedAt());
    }
}
