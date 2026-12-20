package com.cinema.payment.application;

import com.cinema.common.web.ApiException;
import com.cinema.payment.infrastructure.persistence.IdempotencyStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Reusable HTTP idempotency component backed by {@link IdempotencyStore}.
 * <ul>
 *   <li>Same key + same request hash + completed -> replays stored status code and body.</li>
 *   <li>Same key + different request hash -> 422 {@code IDEMPOTENCY_KEY_REUSED}.</li>
 *   <li>Same key + in-progress -> 409 {@code IDEMPOTENCY_IN_PROGRESS}.</li>
 *   <li>New key -> executes the business action and persists the serialized response in the same transaction;
 *       releases the key if the action throws.</li>
 * </ul>
 */
@Component
public class IdempotencyService {

    private static final HexFormat HEX = HexFormat.of();

    private final IdempotencyStore store;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public IdempotencyService(IdempotencyStore store,
                              ObjectMapper objectMapper,
                              PlatformTransactionManager transactionManager) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public record ExecutionOutcome<T>(int statusCode, T body, Runnable afterCommit) {
        public static <T> ExecutionOutcome<T> of(int statusCode, T body) {
            return new ExecutionOutcome<>(statusCode, body, null);
        }

        public static <T> ExecutionOutcome<T> of(int statusCode, T body, Runnable afterCommit) {
            return new ExecutionOutcome<>(statusCode, body, afterCommit);
        }
    }

    public record IdempotentResult<T>(int statusCode, T body, boolean replayed) {
    }

    public <T> IdempotentResult<T> execute(String idempotencyKey,
                                           String userId,
                                           String requestFingerprint,
                                           Class<T> responseType,
                                           Supplier<ExecutionOutcome<T>> action) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw ApiException.badRequest("MISSING_IDEMPOTENCY_KEY", "Idempotency-Key header is required");
        }
        String key = idempotencyKey.trim();
        String requestHash = sha256Hex(requestFingerprint);

        if (!store.tryReserve(key, userId, requestHash)) {
            return handleExisting(key, userId, requestHash, responseType);
        }

        ExecutionOutcome<T> outcome;
        try {
            outcome = transactionTemplate.execute(status -> {
                ExecutionOutcome<T> result = action.get();
                String serialized = serialize(result.body());
                store.complete(key, userId, result.statusCode(), serialized);
                return result;
            });
        } catch (RuntimeException ex) {
            store.delete(key, userId);
            throw ex;
        }

        if (outcome == null) {
            store.delete(key, userId);
            throw new IllegalStateException("Idempotent action returned null outcome");
        }

        if (outcome.afterCommit() != null) {
            outcome.afterCommit().run();
        }
        return new IdempotentResult<>(outcome.statusCode(), outcome.body(), false);
    }

    private <T> IdempotentResult<T> handleExisting(String key, String userId, String requestHash, Class<T> responseType) {
        IdempotencyStore.StoredRecord existing = store.find(key, userId)
                .orElseThrow(() -> ApiException.conflict(
                        "IDEMPOTENCY_IN_PROGRESS",
                        "A request with this Idempotency-Key is currently being processed; please retry"));

        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request payload");
        }
        if (!existing.isCompleted()) {
            throw ApiException.conflict(
                    "IDEMPOTENCY_IN_PROGRESS",
                    "A request with this Idempotency-Key is already in progress");
        }
        T body = deserialize(existing.responseBody(), responseType);
        return new IdempotentResult<>(existing.statusCode(), body, true);
    }

    public String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private String serialize(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize idempotent response", e);
        }
    }

    private <T> T deserialize(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot deserialize stored idempotent response", e);
        }
    }
}
