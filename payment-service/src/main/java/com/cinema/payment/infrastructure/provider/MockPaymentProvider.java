package com.cinema.payment.infrastructure.provider;

import com.cinema.payment.config.PaymentProperties;
import com.cinema.payment.infrastructure.security.HmacSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Simulates an external payment gateway. After a configurable delay ({@code PAYMENT_PROVIDER_DELAY_MS}),
 * it posts a signed webhook callback to {@code PAYMENT_WEBHOOK_URL} with {@code X-Signature}.
 */
@Component
public class MockPaymentProvider implements PaymentProvider {

    private static final Logger log = LoggerFactory.getLogger(MockPaymentProvider.class);

    private final PaymentProperties properties;
    private final HmacSigner hmacSigner;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final ScheduledExecutorService scheduler;

    public MockPaymentProvider(PaymentProperties properties,
                               HmacSigner hmacSigner,
                               ObjectMapper objectMapper,
                               RestClient paymentRestClient) {
        this.properties = properties;
        this.hmacSigner = hmacSigner;
        this.objectMapper = objectMapper;
        this.restClient = paymentRestClient;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "mock-payment-provider");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public String providerName() {
        return "MOCK_CARD";
    }

    @Override
    public boolean supports(String method) {
        if (method == null) {
            return false;
        }
        String normalized = method.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("MOCK_CARD") || normalized.equals("MOCK") || normalized.startsWith("MOCK_");
    }

    @Override
    public void initiatePayment(ProviderPaymentRequest request) {
        long delayMs = Math.max(0, properties.providerDelayMs());
        log.info("MockPaymentProvider scheduled webhook for bookingId={} transactionRef={} simulate={} delayMs={}",
                request.bookingId(), request.transactionRef(), request.simulate(), delayMs);
        scheduler.schedule(() -> deliverWebhook(request), delayMs, TimeUnit.MILLISECONDS);
    }

    void deliverWebhook(ProviderPaymentRequest request) {
        try {
            boolean fail = "FAIL".equalsIgnoreCase(request.simulate());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("transactionRef", request.transactionRef());
            body.put("bookingId", request.bookingId().toString());
            body.put("status", fail ? "FAILED" : "SUCCESS");
            body.put("reason", fail ? "Simulated payment failure" : null);

            String rawJson = objectMapper.writeValueAsString(body);
            String signature = hmacSigner.sign(rawJson, properties.webhookSecret());

            restClient.post()
                    .uri(properties.webhookUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Signature", signature)
                    .body(rawJson)
                    .retrieve()
                    .toBodilessEntity();

            log.info("MockPaymentProvider delivered webhook bookingId={} transactionRef={} status={}",
                    request.bookingId(), request.transactionRef(), body.get("status"));
        } catch (Exception e) {
            log.warn("MockPaymentProvider failed to deliver webhook bookingId={} transactionRef={}: {}",
                    request.bookingId(), request.transactionRef(), e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }
}
