# 0003 — Saga Choreography with Transactional Outbox & Idempotent Inbox

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

Confirming a ticket spans `booking-service`, `payment-service`, and `notification-service`, each with its own database. If `booking-service` commits a booking to PostgreSQL and then crashes before publishing `BookingCreated` to Kafka (the dual-write problem), the payment is never initiated. Likewise, a late `PaymentSucceeded` webhook arriving after a booking's 10-minute TTL expires must not double-sell seats or silently keep the customer's money.

How do we achieve eventual consistency and reliable compensation across services?

## Decision Drivers

- Eliminate dual-write inconsistencies between PostgreSQL and Kafka.
- Handle failure and edge cases cleanly: payment failure, user cancellation, hold expiration, and late payment webhooks.
- Ensure horizontal scalability (multiple `booking-service` replicas must not publish duplicate outbox rows or race on scheduled jobs).
- Keep the architecture simple without introducing a heavyweight workflow engine.

## Considered Options

1. **2-Phase Commit (XA / JTA)** across PostgreSQL and Kafka.
2. **Orchestrated Saga** with a dedicated workflow engine (Temporal / Camunda).
3. **Choreographed Saga with Transactional Outbox (`FOR UPDATE SKIP LOCKED`) + Idempotent Inbox (`processed_event`)**, where `booking-service` owns the booking state machine.

## Decision Outcome

Chosen option: **Choreographed Saga + Transactional Outbox + Idempotent Inbox**, implemented once in `common-lib` (`OutboxWriter`, `OutboxRelay`, `InboxGuard`) and reused by `booking-service` and `payment-service`.

State transitions owned by `booking-service`:
- `PENDING` + `PaymentSucceeded` → `CONFIRMED` (seats marked sold, emits `BookingConfirmed`).
- `PENDING` + `PaymentFailed` / user cancel → `CANCELLED` (releases Redis holds, emits `BookingCancelled`).
- `PENDING` + TTL elapsed → `EXPIRED` (releases holds, emits `BookingExpired` → `payment-service` cancels pending payment).
- `EXPIRED`/`CANCELLED` + late `PaymentSucceeded` → emits `RefundRequested` → `payment-service` refunds and emits `PaymentRefunded`.

### Consequences

- **Good**: Outbox rows are inserted in the exact same ACID PostgreSQL transaction as business state changes, guaranteeing at-least-once publishing without 2PC.
- **Good**: `OutboxRelay` uses `SELECT ... FOR UPDATE SKIP LOCKED`, making polling safe across multiple replicas without duplicate Kafka publishes.
- **Good**: `InboxGuard` (`processed_event` primary key on `event_id`, or Mongo unique index in `notification-service`) makes every Kafka consumer idempotent.
- **Good**: `outbox_pending` gauge metric gives immediate visibility into Kafka outages via Prometheus alerts.
- **Bad**: Adds slight end-to-end latency (relay poll interval) and requires clients to poll or subscribe via WebSocket for final confirmation.
- **Bad**: Choreography becomes harder to trace as more services join; mitigated by OpenTelemetry trace propagation through Kafka headers into Grafana Tempo.
