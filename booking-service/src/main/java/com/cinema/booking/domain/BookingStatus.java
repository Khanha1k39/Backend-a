package com.cinema.booking.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Lifecycle state machine for a booking.
 * <pre>
 *   PENDING   -> CONFIRMED | CANCELLED | EXPIRED
 *   CONFIRMED -> CHECKED_IN
 * </pre>
 */
public enum BookingStatus {
    PENDING,
    CONFIRMED,
    CANCELLED,
    EXPIRED,
    CHECKED_IN;

    public Set<BookingStatus> allowedNextStates() {
        return switch (this) {
            case PENDING -> EnumSet.of(CONFIRMED, CANCELLED, EXPIRED);
            case CONFIRMED -> EnumSet.of(CHECKED_IN);
            case CANCELLED, EXPIRED, CHECKED_IN -> EnumSet.noneOf(BookingStatus.class);
        };
    }

    public boolean canTransitionTo(BookingStatus target) {
        return allowedNextStates().contains(target);
    }
}
