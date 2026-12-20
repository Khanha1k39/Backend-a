package com.cinema.cinema.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public enum SeatType {
    STANDARD(BigDecimal.ONE),
    VIP(new BigDecimal("1.5")),
    COUPLE(new BigDecimal("2.0"));

    private final BigDecimal multiplier;

    SeatType(BigDecimal multiplier) {
        this.multiplier = multiplier;
    }

    public BigDecimal multiplier() {
        return multiplier;
    }

    /** Computes VND seat price rounded to whole dong (scale 0). */
    public BigDecimal priceFor(BigDecimal basePrice) {
        return basePrice.multiply(multiplier).setScale(0, RoundingMode.HALF_UP);
    }
}
