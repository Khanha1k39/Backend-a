package com.cinema.payment.domain;

import com.cinema.common.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    @Test
    void happyPathPendingToProcessingToSucceededToRefunded() {
        Payment payment = Payment.createPending(
                UUID.randomUUID(), "user-1", "user1@cinema.local", new BigDecimal("180000"), "VND");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);

        payment.startCheckout("MOCK_CARD", "TXN-1");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(payment.getTransactionRef()).isEqualTo("TXN-1");

        assertThat(payment.markSucceeded("TXN-1")).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

        // Duplicate success is a no-op
        assertThat(payment.markSucceeded("TXN-1")).isFalse();

        assertThat(payment.refund("Late compensation")).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payment.refund("Again")).isFalse();
    }

    @Test
    void lateSuccessAfterCancellationStillRecordsSucceededForCompensation() {
        Payment payment = Payment.createPending(
                UUID.randomUUID(), "user-1", "user1@cinema.local", new BigDecimal("120000"), "VND");
        payment.startCheckout("MOCK_CARD", "TXN-2");
        assertThat(payment.cancel("Booking expired")).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);

        // Late webhook arrives after booking expired -> must record SUCCEEDED so saga refunds it
        assertThat(payment.markSucceeded("TXN-2")).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.getFailureReason()).isNull();
    }

    @Test
    void checkoutRejectedWhenNotPending() {
        Payment payment = Payment.createPending(
                UUID.randomUUID(), "user-1", "user1@cinema.local", new BigDecimal("90000"), "VND");
        payment.startCheckout("MOCK_CARD", "TXN-3");

        assertThatThrownBy(() -> payment.startCheckout("MOCK_CARD", "TXN-4"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void failureAndCancelTransitions() {
        Payment payment = Payment.createPending(
                UUID.randomUUID(), "user-1", "user1@cinema.local", new BigDecimal("90000"), "VND");
        payment.startCheckout("MOCK_CARD", "TXN-5");

        assertThat(payment.markFailed("Insufficient funds")).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo("Insufficient funds");
        assertThat(payment.cancel("Too late")).isFalse();
        assertThat(payment.refund("Never succeeded")).isFalse();
    }
}
