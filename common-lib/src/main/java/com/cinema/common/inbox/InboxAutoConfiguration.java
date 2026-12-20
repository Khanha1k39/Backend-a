package com.cinema.common.inbox;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@AutoConfiguration(after = JdbcTemplateAutoConfiguration.class)
@ConditionalOnClass(JdbcTemplate.class)
@ConditionalOnProperty(prefix = "app.inbox", name = "enabled", havingValue = "true")
public class InboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public InboxGuard inboxGuard(JdbcTemplate jdbcTemplate) {
        return new InboxGuard(jdbcTemplate);
    }

    /**
     * Idempotent consumer ("inbox") guard. Call {@link #markProcessed(UUID)} inside the same
     * transaction as the side effects of handling the event; returns false for duplicates.
     */
    public static class InboxGuard {
        private final JdbcTemplate jdbcTemplate;

        public InboxGuard(JdbcTemplate jdbcTemplate) {
            this.jdbcTemplate = jdbcTemplate;
        }

        public boolean markProcessed(UUID eventId) {
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("InboxGuard.markProcessed must be called inside a transaction");
            }
            int inserted = jdbcTemplate.update(
                    "INSERT INTO processed_event (event_id, processed_at) VALUES (?, now()) ON CONFLICT DO NOTHING",
                    eventId);
            return inserted == 1;
        }
    }
}
