package com.cinema.payment.application;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.inbox.InboxAutoConfiguration.InboxGuard;
import com.cinema.common.outbox.OutboxWriter;
import com.cinema.common.security.CurrentUser;
import com.cinema.common.web.ApiException;
import com.cinema.payment.api.CheckoutRequest;
import com.cinema.payment.api.PaymentDto;
import com.cinema.payment.api.WebhookRequest;
import com.cinema.payment.config.PaymentProperties;
import com.cinema.payment.domain.Payment;
import com.cinema.payment.infrastructure.persistence.PaymentRepository;
import com.cinema.payment.infrastructure.persistence.WebhookEventRepository;
import com.cinema.payment.infrastructure.provider.PaymentProvider;
import com.cinema.payment.infrastructure.provider.PaymentProviderRegistry;
import com.cinema.payment.infrastructure.provider.ProviderPaymentRequest;
import com.cinema.payment.infrastructure.security.HmacSigner;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final IdempotencyService idempotencyService;
    private final PaymentProviderRegistry providerRegistry;
    private final HmacSigner hmacSigner;
    private final PaymentProperties properties;
    private final InboxGuard inboxGuard;
    private final OutboxWriter outboxWriter;
    private final EventJson eventJson;
    private final ObjectMapper objectMapper;
    private final Counter paymentSucceededCounter;
    private final Counter paymentFailedCounter;

    public PaymentService(PaymentRepository paymentRepository,
                          WebhookEventRepository webhookEventRepository,
                          IdempotencyService idempotencyService,
                          PaymentProviderRegistry providerRegistry,
                          HmacSigner hmacSigner,
                          PaymentProperties properties,
                          InboxGuard inboxGuard,
                          OutboxWriter outboxWriter,
                          EventJson eventJson,
                          ObjectMapper objectMapper,
                          MeterRegistry meterRegistry) {
        this.paymentRepository = paymentRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.idempotencyService = idempotencyService;
        this.providerRegistry = providerRegistry;
        this.hmacSigner = hmacSigner;
        this.properties = properties;
        this.inboxGuard = inboxGuard;
        this.outboxWriter = outboxWriter;
        this.eventJson = eventJson;
        this.objectMapper = objectMapper;
        this.paymentSucceededCounter = Counter.builder("payment_succeeded_total")
                .description("Total number of payments that succeeded")
                .register(meterRegistry);
        this.paymentFailedCounter = Counter.builder("payment_failed_total")
                .description("Total number of payments that failed")
                .register(meterRegistry);
    }

    @Transactional(readOnly = true)
    public PaymentDto getByBookingId(UUID bookingId) {
        Payment payment = paymentRepository.findByBookingId(bookingId)
                .orElseThrow(() -> ApiException.notFound("Payment for booking", bookingId));
        String currentUserId = CurrentUser.id();
        if (!payment.getUserId().equals(currentUserId) && !CurrentUser.hasRole("ADMIN")) {
            throw ApiException.forbidden("You are not allowed to view this payment");
        }
        return PaymentDto.from(payment);
    }

    public IdempotencyService.IdempotentResult<PaymentDto> checkout(UUID bookingId,
                                                                    CheckoutRequest request,
                                                                    String idempotencyKey) {
        String userId = CurrentUser.id();
        String normalizedMethod = request.method().trim().toUpperCase(Locale.ROOT);
        String normalizedSimulate = normalizeSimulate(request.simulate());
        String fingerprint = bookingId + "|" + normalizedMethod + "|" + normalizedSimulate;

        return idempotencyService.execute(
                idempotencyKey,
                userId,
                fingerprint,
                PaymentDto.class,
                () -> {
                    Payment payment = paymentRepository.findByBookingId(bookingId)
                            .orElseThrow(() -> ApiException.notFound("Payment for booking", bookingId));

                    if (!payment.getUserId().equals(userId)) {
                        throw ApiException.forbidden("Only the booking owner can initiate checkout");
                    }

                    PaymentProvider provider = providerRegistry.resolve(normalizedMethod);
                    String transactionRef = "TXN-" + UUID.randomUUID();
                    payment.startCheckout(provider.providerName(), transactionRef);
                    Payment saved = paymentRepository.saveAndFlush(payment);

                    ProviderPaymentRequest providerReq = new ProviderPaymentRequest(
                            saved.getId(),
                            saved.getBookingId(),
                            saved.getTransactionRef(),
                            saved.getAmount(),
                            saved.getCurrency(),
                            normalizedMethod,
                            normalizedSimulate);

                    return IdempotencyService.ExecutionOutcome.of(
                            HttpStatus.ACCEPTED.value(),
                            PaymentDto.from(saved),
                            () -> provider.initiatePayment(providerReq));
                });
    }

    @Transactional
    public void handleWebhook(String rawBody, String signature) {
        if (!hmacSigner.verify(rawBody, signature, properties.webhookSecret())) {
            log.warn("Rejected webhook with invalid HMAC signature");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Invalid webhook signature");
        }

        WebhookRequest request = parseWebhook(rawBody);
        validateWebhook(request);

        String normalizedStatus = normalizeWebhookStatus(request.status());
        boolean firstTime = webhookEventRepository.recordIfAbsent(
                request.transactionRef(), request.bookingId(), normalizedStatus);
        if (!firstTime) {
            log.info("Duplicate webhook ignored for transactionRef={}", request.transactionRef());
            return;
        }

        Payment payment = paymentRepository.findByTransactionRef(request.transactionRef())
                .or(() -> paymentRepository.findByBookingId(request.bookingId()))
                .orElseThrow(() -> ApiException.notFound("Payment for booking", request.bookingId()));

        if ("SUCCESS".equals(normalizedStatus)) {
            if (payment.markSucceeded(request.transactionRef())) {
                paymentRepository.save(payment);
                String provider = payment.getProvider() != null ? payment.getProvider() : "MOCK_CARD";
                outboxWriter.write(
                        Topics.PAYMENT_EVENTS,
                        Topics.EventTypes.PAYMENT_SUCCEEDED,
                        payment.getBookingId().toString(),
                        new Events.PaymentSucceeded(
                                payment.getBookingId(),
                                payment.getId(),
                                payment.getAmount(),
                                payment.getCurrency(),
                                provider,
                                payment.getTransactionRef()));
                paymentSucceededCounter.increment();
                log.info("Payment succeeded paymentId={} bookingId={} transactionRef={}",
                        payment.getId(), payment.getBookingId(), payment.getTransactionRef());
            }
        } else {
            String reason = (request.reason() == null || request.reason().isBlank())
                    ? "Payment declined by provider"
                    : request.reason();
            if (payment.markFailed(reason)) {
                paymentRepository.save(payment);
                outboxWriter.write(
                        Topics.PAYMENT_EVENTS,
                        Topics.EventTypes.PAYMENT_FAILED,
                        payment.getBookingId().toString(),
                        new Events.PaymentFailed(payment.getBookingId(), payment.getId(), reason));
                paymentFailedCounter.increment();
                log.info("Payment failed paymentId={} bookingId={} reason={}",
                        payment.getId(), payment.getBookingId(), reason);
            }
        }
    }

    @Transactional
    public void handleBookingEvent(EventEnvelope envelope) {
        if (!inboxGuard.markProcessed(envelope.eventId())) {
            log.debug("Duplicate booking event ignored eventId={} type={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }

        switch (envelope.eventType()) {
            case Topics.EventTypes.BOOKING_CREATED -> onBookingCreated(
                    eventJson.payload(envelope, Events.BookingCreated.class));
            case Topics.EventTypes.BOOKING_EXPIRED -> onBookingExpired(
                    eventJson.payload(envelope, Events.BookingExpired.class));
            case Topics.EventTypes.BOOKING_CANCELLED -> onBookingCancelled(
                    eventJson.payload(envelope, Events.BookingCancelled.class));
            case Topics.EventTypes.REFUND_REQUESTED -> onRefundRequested(
                    eventJson.payload(envelope, Events.RefundRequested.class));
            default -> log.debug("Ignoring booking event type={}", envelope.eventType());
        }
    }

    private void onBookingCreated(Events.BookingCreated event) {
        if (paymentRepository.findByBookingId(event.bookingId()).isPresent()) {
            log.debug("Payment already exists for bookingId={}", event.bookingId());
            return;
        }
        Payment payment = Payment.createPending(
                event.bookingId(),
                event.userId(),
                event.userEmail(),
                event.totalAmount(),
                event.currency());
        paymentRepository.save(payment);
        log.info("Created PENDING payment paymentId={} bookingId={} amount={} {}",
                payment.getId(), payment.getBookingId(), payment.getAmount(), payment.getCurrency());
    }

    private void onBookingExpired(Events.BookingExpired event) {
        paymentRepository.findByBookingId(event.bookingId()).ifPresent(payment -> {
            if (payment.cancel("Booking expired")) {
                paymentRepository.save(payment);
                log.info("Cancelled payment due to booking expiration paymentId={} bookingId={}",
                        payment.getId(), payment.getBookingId());
            }
        });
    }

    private void onBookingCancelled(Events.BookingCancelled event) {
        paymentRepository.findByBookingId(event.bookingId()).ifPresent(payment -> {
            String reason = (event.reason() == null || event.reason().isBlank())
                    ? "Booking cancelled"
                    : event.reason();
            if (payment.cancel(reason)) {
                paymentRepository.save(payment);
                log.info("Cancelled payment due to booking cancellation paymentId={} bookingId={}",
                        payment.getId(), payment.getBookingId());
            }
        });
    }

    private void onRefundRequested(Events.RefundRequested event) {
        Optional<Payment> found = paymentRepository.findByBookingId(event.bookingId());
        if (found.isEmpty() && event.paymentId() != null) {
            found = paymentRepository.findById(event.paymentId());
        }
        found.ifPresentOrElse(payment -> {
            String reason = (event.reason() == null || event.reason().isBlank())
                    ? "Saga compensation refund"
                    : event.reason();
            if (payment.refund(reason)) {
                paymentRepository.save(payment);
                outboxWriter.write(
                        Topics.PAYMENT_EVENTS,
                        Topics.EventTypes.PAYMENT_REFUNDED,
                        payment.getBookingId().toString(),
                        new Events.PaymentRefunded(
                                payment.getBookingId(),
                                payment.getId(),
                                payment.getUserId(),
                                payment.getUserEmail(),
                                payment.getAmount(),
                                payment.getCurrency()));
                log.info("Refunded payment paymentId={} bookingId={}", payment.getId(), payment.getBookingId());
            } else {
                log.info("Ignored RefundRequested for bookingId={} because payment status is {}",
                        event.bookingId(), payment.getStatus());
            }
        }, () -> log.warn("RefundRequested for unknown bookingId={}", event.bookingId()));
    }

    private WebhookRequest parseWebhook(String rawBody) {
        try {
            return objectMapper.readValue(rawBody, WebhookRequest.class);
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("INVALID_WEBHOOK_PAYLOAD", "Malformed webhook JSON payload");
        }
    }

    private void validateWebhook(WebhookRequest request) {
        if (request == null || request.transactionRef() == null || request.transactionRef().isBlank()
                || request.bookingId() == null || request.status() == null || request.status().isBlank()) {
            throw ApiException.badRequest(
                    "INVALID_WEBHOOK_PAYLOAD",
                    "transactionRef, bookingId and status are required");
        }
    }

    private String normalizeWebhookStatus(String status) {
        String upper = status.trim().toUpperCase(Locale.ROOT);
        if ("SUCCESS".equals(upper) || "SUCCEEDED".equals(upper)) {
            return "SUCCESS";
        }
        if ("FAILED".equals(upper) || "FAIL".equals(upper)) {
            return "FAILED";
        }
        throw ApiException.badRequest("INVALID_WEBHOOK_STATUS", "Unsupported webhook status: " + status);
    }

    private String normalizeSimulate(String simulate) {
        if (simulate == null || simulate.isBlank()) {
            return "SUCCESS";
        }
        String upper = simulate.trim().toUpperCase(Locale.ROOT);
        if (!"SUCCESS".equals(upper) && !"FAIL".equals(upper)) {
            throw ApiException.badRequest("INVALID_SIMULATE_VALUE", "simulate must be SUCCESS or FAIL");
        }
        return upper;
    }
}
