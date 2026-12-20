package com.cinema.booking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.booking")
public record BookingProperties(
        @DefaultValue("600") long holdTtlSeconds,
        @DefaultValue("8") int maxSeatsPerBooking,
        @DefaultValue("20") int queueAdmitPerSecond,
        @DefaultValue("600") long queueAdmittedTtlSeconds,
        @DefaultValue("24") long idempotencyTtlHours,
        @DefaultValue("5000") long expiryPollIntervalMs,
        @DefaultValue("1000") long queueAdmitIntervalMs,
        @DefaultValue("30") long showtimeCacheTtlSeconds,
        @DefaultValue("2000") long grpcDeadlineMs,
        @DefaultValue("VND") String currency) {
}
