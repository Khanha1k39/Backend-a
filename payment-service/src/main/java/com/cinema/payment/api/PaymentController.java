package com.cinema.payment.api;

import com.cinema.payment.application.IdempotencyService;
import com.cinema.payment.application.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Checkout, payment status, and provider webhooks")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/booking/{bookingId}")
    @Operation(summary = "Get payment details for a booking (owner or ADMIN)")
    public PaymentDto getByBookingId(@PathVariable UUID bookingId) {
        return paymentService.getByBookingId(bookingId);
    }

    @PostMapping("/booking/{bookingId}/checkout")
    @Operation(summary = "Start asynchronous payment checkout for a booking (idempotent)")
    public ResponseEntity<PaymentDto> checkout(
            @PathVariable UUID bookingId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CheckoutRequest request) {
        IdempotencyService.IdempotentResult<PaymentDto> result =
                paymentService.checkout(bookingId, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/webhook")
    @Operation(summary = "Receive signed webhook notification from payment provider")
    public ResponseEntity<Map<String, String>> webhook(
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody String rawBody) {
        paymentService.handleWebhook(rawBody, signature);
        return ResponseEntity.ok(Map.of("status", "received"));
    }
}
