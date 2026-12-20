package com.cinema.common.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.outbox")
public record OutboxProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("100") int batchSize,
        @DefaultValue("500") long pollIntervalMs,
        @DefaultValue("10000") long sendTimeoutMs,
        @DefaultValue("7") int retentionDays) {
}
