package com.cinema.payment.application;

import com.cinema.common.web.ApiException;
import com.cinema.payment.infrastructure.persistence.IdempotencyStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private IdempotencyStore store;

    @Mock
    private PlatformTransactionManager txManager;

    private IdempotencyService service;
    private ObjectMapper objectMapper;

    record SampleResponse(String id, String status) {
    }

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        lenient().when(txManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        service = new IdempotencyService(store, objectMapper, txManager);
    }

    @Test
    void newKeyExecutesActionPersistsResponseAndRunsAfterCommit() {
        when(store.tryReserve(eq("key-1"), eq("user-1"), anyString())).thenReturn(true);
        AtomicBoolean afterCommitRan = new AtomicBoolean(false);

        IdempotencyService.IdempotentResult<SampleResponse> result = service.execute(
                "key-1",
                "user-1",
                "booking-1|MOCK_CARD|SUCCESS",
                SampleResponse.class,
                () -> IdempotencyService.ExecutionOutcome.of(
                        202,
                        new SampleResponse("p-1", "PROCESSING"),
                        () -> afterCommitRan.set(true)));

        assertThat(result.replayed()).isFalse();
        assertThat(result.statusCode()).isEqualTo(202);
        assertThat(result.body()).isEqualTo(new SampleResponse("p-1", "PROCESSING"));
        assertThat(afterCommitRan).isTrue();
        verify(store).complete(eq("key-1"), eq("user-1"), eq(202), anyString());
    }

    @Test
    void sameKeyAndSameBodyReplaysStoredResponseWithoutRunningAction() throws Exception {
        String fingerprint = "booking-1|MOCK_CARD|SUCCESS";
        String hash = service.sha256Hex(fingerprint);
        String json = objectMapper.writeValueAsString(new SampleResponse("p-1", "PROCESSING"));

        when(store.tryReserve("key-1", "user-1", hash)).thenReturn(false);
        when(store.find("key-1", "user-1"))
                .thenReturn(Optional.of(new IdempotencyStore.StoredRecord("key-1", "user-1", hash, json, 202)));

        AtomicInteger calls = new AtomicInteger(0);
        IdempotencyService.IdempotentResult<SampleResponse> result = service.execute(
                "key-1",
                "user-1",
                fingerprint,
                SampleResponse.class,
                () -> {
                    calls.incrementAndGet();
                    return IdempotencyService.ExecutionOutcome.of(202, new SampleResponse("p-2", "PROCESSING"));
                });

        assertThat(result.replayed()).isTrue();
        assertThat(result.statusCode()).isEqualTo(202);
        assertThat(result.body()).isEqualTo(new SampleResponse("p-1", "PROCESSING"));
        assertThat(calls.get()).isZero();
    }

    @Test
    void sameKeyWithDifferentBodyReturns422() {
        String originalHash = service.sha256Hex("booking-1|MOCK_CARD|SUCCESS");
        String newFingerprint = "booking-1|MOCK_CARD|FAIL";
        String newHash = service.sha256Hex(newFingerprint);

        when(store.tryReserve("key-1", "user-1", newHash)).thenReturn(false);
        when(store.find("key-1", "user-1"))
                .thenReturn(Optional.of(new IdempotencyStore.StoredRecord("key-1", "user-1", originalHash, "{}", 202)));

        assertThatThrownBy(() -> service.execute(
                "key-1", "user-1", newFingerprint, SampleResponse.class,
                () -> IdempotencyService.ExecutionOutcome.of(202, new SampleResponse("p-2", "PROCESSING"))))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                });
    }

    @Test
    void concurrentInProgressDuplicateReturns409() {
        String fingerprint = "booking-1|MOCK_CARD|SUCCESS";
        String hash = service.sha256Hex(fingerprint);

        when(store.tryReserve("key-1", "user-1", hash)).thenReturn(false);
        when(store.find("key-1", "user-1"))
                .thenReturn(Optional.of(new IdempotencyStore.StoredRecord("key-1", "user-1", hash, null, null)));

        assertThatThrownBy(() -> service.execute(
                "key-1", "user-1", fingerprint, SampleResponse.class,
                () -> IdempotencyService.ExecutionOutcome.of(202, new SampleResponse("p-2", "PROCESSING"))))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("IDEMPOTENCY_IN_PROGRESS");
                });
    }

    @Test
    void actionExceptionDeletesReservationSoClientCanRetry() {
        when(store.tryReserve(eq("key-err"), eq("user-1"), anyString())).thenReturn(true);

        assertThatThrownBy(() -> service.execute(
                "key-err", "user-1", "booking-1|MOCK_CARD|SUCCESS", SampleResponse.class,
                () -> {
                    throw ApiException.forbidden("Not owner");
                }))
                .isInstanceOf(ApiException.class);

        verify(store).delete("key-err", "user-1");
        verify(store, never()).complete(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    void missingIdempotencyKeyThrows400() {
        assertThatThrownBy(() -> service.execute(
                "   ", "user-1", "fp", SampleResponse.class,
                () -> IdempotencyService.ExecutionOutcome.of(202, new SampleResponse("p", "PROCESSING"))))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
