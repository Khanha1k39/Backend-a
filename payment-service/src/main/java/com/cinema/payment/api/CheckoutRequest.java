package com.cinema.payment.api;

import jakarta.validation.constraints.NotBlank;

public record CheckoutRequest(
        @NotBlank(message = "method is required") String method,
        String simulate) {
}
