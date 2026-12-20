package com.cinema.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.payment")
public record PaymentProperties(
        @DefaultValue("change-me-webhook-secret") String webhookSecret,
        @DefaultValue("http://localhost:8084/api/payments/webhook") String webhookUrl,
        @DefaultValue("1500") long providerDelayMs) {
}
