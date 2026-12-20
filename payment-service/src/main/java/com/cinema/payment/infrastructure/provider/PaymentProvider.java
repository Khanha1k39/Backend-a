package com.cinema.payment.infrastructure.provider;

/**
 * Strategy interface for external payment gateways (e.g., Mock, VNPay, Stripe).
 * Implementations initiate asynchronous payment processing and notify the service via webhook.
 */
public interface PaymentProvider {

    String providerName();

    boolean supports(String method);

    void initiatePayment(ProviderPaymentRequest request);
}
