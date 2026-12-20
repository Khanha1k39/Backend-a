package com.cinema.payment.domain;

import com.cinema.common.web.ApiException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment aggregate linked 1-to-1 with a booking.
 * Encapsulates valid state transitions across checkout, webhook settlement, cancellation, and saga refund.
 */
@Entity
@Table(name = "payment")
public class Payment {

    @Id
    private UUID id;

    @Column(name = "booking_id", nullable = false, unique = true)
    private UUID bookingId;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "user_email", length = 255)
    private String userEmail;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 10)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(length = 50)
    private String provider;

    @Column(name = "transaction_ref", unique = true, length = 100)
    private String transactionRef;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected Payment() {
    }

    public static Payment createPending(UUID bookingId, String userId, String userEmail,
                                        BigDecimal amount, String currency) {
        Objects.requireNonNull(bookingId, "bookingId is required");
        Objects.requireNonNull(userId, "userId is required");
        Objects.requireNonNull(amount, "amount is required");

        Instant now = Instant.now();
        Payment payment = new Payment();
        payment.id = UUID.randomUUID();
        payment.bookingId = bookingId;
        payment.userId = userId;
        payment.userEmail = userEmail;
        payment.amount = amount;
        payment.currency = (currency == null || currency.isBlank()) ? "VND" : currency;
        payment.status = PaymentStatus.PENDING;
        payment.createdAt = now;
        payment.updatedAt = now;
        return payment;
    }

    /** Transitions a PENDING payment to PROCESSING when checkout begins. */
    public void startCheckout(String provider, String transactionRef) {
        if (this.status != PaymentStatus.PENDING) {
            throw ApiException.conflict(
                    "INVALID_PAYMENT_STATE",
                    "Payment for booking " + bookingId + " cannot be checked out in status " + status);
        }
        this.status = PaymentStatus.PROCESSING;
        this.provider = provider;
        this.transactionRef = transactionRef;
        this.failureReason = null;
        this.updatedAt = Instant.now();
    }

    /**
     * Records provider success. Even if the booking was already cancelled/expired while the payment
     * was in flight, we still record SUCCEEDED so booking-service can trigger saga refund compensation.
     */
    public boolean markSucceeded(String transactionRef) {
        if (this.status == PaymentStatus.SUCCEEDED || this.status == PaymentStatus.REFUNDED) {
            return false;
        }
        this.status = PaymentStatus.SUCCEEDED;
        if (transactionRef != null && !transactionRef.isBlank()) {
            this.transactionRef = transactionRef;
        }
        this.failureReason = null;
        this.updatedAt = Instant.now();
        return true;
    }

    /** Records provider failure for an active payment. */
    public boolean markFailed(String reason) {
        if (this.status != PaymentStatus.PENDING && this.status != PaymentStatus.PROCESSING) {
            return false;
        }
        this.status = PaymentStatus.FAILED;
        this.failureReason = reason;
        this.updatedAt = Instant.now();
        return true;
    }

    /** Cancels a PENDING or PROCESSING payment when the booking expires or is cancelled. */
    public boolean cancel(String reason) {
        if (this.status != PaymentStatus.PENDING && this.status != PaymentStatus.PROCESSING) {
            return false;
        }
        this.status = PaymentStatus.CANCELLED;
        this.failureReason = reason;
        this.updatedAt = Instant.now();
        return true;
    }

    /** Refunds a SUCCEEDED payment upon saga compensation (RefundRequested). */
    public boolean refund(String reason) {
        if (this.status != PaymentStatus.SUCCEEDED) {
            return false;
        }
        this.status = PaymentStatus.REFUNDED;
        this.failureReason = reason;
        this.updatedAt = Instant.now();
        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public String getUserId() {
        return userId;
    }

    public String getUserEmail() {
        return userEmail;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getProvider() {
        return provider;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
