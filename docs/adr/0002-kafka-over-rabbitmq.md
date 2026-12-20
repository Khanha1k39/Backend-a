# 0002 — Apache Kafka (KRaft) over RabbitMQ for Domain Events

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

Booking lifecycle events (`BookingCreated`, `BookingConfirmed`, `BookingCancelled`, `BookingExpired`, `RefundRequested`) and payment outcomes (`PaymentSucceeded`, `PaymentFailed`, `PaymentRefunded`) must be consumed reliably by multiple downstream services (`payment-service`, `booking-service`, `notification-service`) with strict per-booking ordering.

Which message broker should carry asynchronous domain events?

## Decision Drivers

- Ordering guarantee per `bookingId` (e.g., `BookingCreated` must never be processed after `BookingCancelled` for the same booking).
- Multiple independent consumer groups reading the same event stream (`payment-service` and `notification-service` both subscribe to `booking.events`).
- Replayability for debugging, audit, or adding new consumers later (e.g., analytics).
- Minimal operational footprint without ZooKeeper.

## Considered Options

1. **Apache Kafka (KRaft mode)** (`apache/kafka:3.8.1`).
2. **RabbitMQ** (AMQP exchanges & per-consumer queues).
3. **Redis Streams**.

## Decision Outcome

Chosen option: **Apache Kafka in KRaft mode** with `aggregateId` (`bookingId`) as the partition key, 3 partitions per topic (`booking.events`, `payment.events`), and Dead Letter Topics (`<topic>.DLT`) for poison messages.

### Consequences

- **Good**: Key-based partitioning guarantees strict ordering of all events for a single booking while allowing parallel consumption across replicas.
- **Good**: Durable commit log lets multiple consumer groups consume independently and replay historical events if a new projection or analytics service is introduced.
- **Good**: KRaft removes ZooKeeper, cutting local RAM/container overhead in half compared to legacy Kafka deployments.
- **Bad**: Higher baseline memory (~384 MB heap) than RabbitMQ or Redis Streams; mitigated with explicit heap caps locally and optional AWS MSK in Terraform.
- **Bad**: At-least-once delivery means duplicate deliveries can occur on consumer rebalances; mitigated with idempotent consumers (`InboxGuard` / `processed_event`, see [ADR-0003](0003-saga-choreography-and-transactional-outbox.md)).
