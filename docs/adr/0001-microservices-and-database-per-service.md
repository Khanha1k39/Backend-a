# 0001 — Microservices Architecture with Database-per-Service

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

Cinema ticket booking has sharply asymmetric traffic patterns and domain boundaries: movie catalog reads are cache-heavy and full-text searchable; showtime/hall administration is low-write; seat booking experiences extreme bursty contention during blockbuster releases; payment integration requires strict idempotency and asynchronous webhook handling; and notifications (email + QR generation) are slow I/O work that must never block checkout.

How should we structure the backend services and their data stores?

## Decision Drivers

- Independent scaling of high-contention booking workloads (`booking-service`, `api-gateway`) without scaling catalog or email workloads.
- Strong domain isolation so no service can bypass another service's invariants via direct SQL joins.
- Polyglot persistence where it genuinely helps (PostgreSQL for ACID transactions, Redis for sub-millisecond seat holds, Elasticsearch for movie search, MongoDB for append-only notification logs).
- Practical local developer experience on a single laptop (~14 GB RAM).

## Considered Options

1. **Modular Monolith** with a single PostgreSQL database.
2. **Microservices with Shared Database** (all services read/write one schema).
3. **Microservices with Database-per-Service** (6 services, dedicated logical database/user per service on a shared local Postgres instance; separate RDS/managed stores in production).

## Decision Outcome

Chosen option: **Microservices with Database-per-Service** (`api-gateway`, `movie-service`, `cinema-service`, `booking-service`, `payment-service`, `notification-service`), each owning its own Flyway migrations and database user (`movie_db`, `cinema_db`, `booking_db`, `payment_db`, plus MongoDB `notification_db`).

### Consequences

- **Good**: Clear bounded contexts; `booking-service` can scale horizontally via HPA independently of `movie-service` or `notification-service`.
- **Good**: Schema changes in one service cannot break another service at compile or runtime.
- **Good**: Local development stays lightweight by hosting the 5 logical PostgreSQL databases (including `keycloak_db`) inside one `postgres:16-alpine` container while enforcing strict per-service credentials.
- **Bad**: Cross-service queries (e.g., showtime metadata on a booking) require API calls (gRPC/Feign) or intentional denormalization (`movieTitle`, `cinemaName`, `hallName` stored on booking records).
- **Bad**: Distributed transactions cannot rely on a single database ACID transaction; addressed via Saga + Transactional Outbox (see [ADR-0003](0003-saga-choreography-and-transactional-outbox.md)).
