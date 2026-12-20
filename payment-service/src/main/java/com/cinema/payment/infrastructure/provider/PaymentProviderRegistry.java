package com.cinema.payment.infrastructure.provider;

import com.cinema.common.web.ApiException;
import org.springframework.stereotype.Component;

import java.util.List;

/** Resolves a {@link PaymentProvider} strategy for the requested checkout method. */
@Component
public class PaymentProviderRegistry {

    private final List<PaymentProvider> providers;

    public PaymentProviderRegistry(List<PaymentProvider> providers) {
        this.providers = providers;
    }

    public PaymentProvider resolve(String method) {
        return providers.stream()
                .filter(p -> p.supports(method))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest(
                        "UNSUPPORTED_PAYMENT_METHOD",
                        "Unsupported payment method: " + method));
    }
}
