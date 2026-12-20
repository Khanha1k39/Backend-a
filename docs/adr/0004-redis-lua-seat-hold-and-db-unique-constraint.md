# 0004 — Redis Lua Atomic Seat Hold with Database Unique Constraint

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

During a popular movie launch, hundreds or thousands of customers may try to reserve the exact same seat(s) simultaneously. A multi-seat booking (e.g., `["A5", "A6"]`) must be all-or-nothing: holding `A5` while failing on `A6` would leak temporary locks or require error-prone manual rollbacks. At the same time, Redis is an in-memory store whose data could be lost on failover.

How do we prevent double-booking under high concurrency while keeping hold latency low?

## Decision Drivers

- Zero double-bookings under 1,000+ concurrent requests for the same seat (verified by `load-test/seat-race.js`).
- Atomic all-or-nothing reservation for multi-seat selections with automatic TTL expiration (default 600s).
- Low latency and minimal PostgreSQL lock contention during the temporary hold phase.
- Defense in depth so even a Redis restart/flush cannot result in two confirmed tickets for the same seat.

## Considered Options

1. **PostgreSQL Pessimistic Locking (`SELECT ... FOR UPDATE`)** on a seat table for the hold phase.
2. **PostgreSQL Optimistic Locking (`@Version`)** with retries.
3. **Redis Lua Atomic Scripts for Seat Holds + PostgreSQL `UNIQUE(showtime_id, seat_code)` on `sold_seat`** as the durable final guard.

## Decision Outcome

Chosen option: **Two-layer defense — Redis Lua scripts for atomic holds/releases/confirms + PostgreSQL `UNIQUE(showtime_id, seat_code)` on `sold_seat`**.

- Redis keys: `seat:hold:{showtimeId}:{seatCode}` (with `EX 600`), `seat:sold:{showtimeId}` (rebuilt from DB on cache miss).
- A single Redis Lua script checks that none of the requested seats are in `seat:sold` or currently held in `seat:hold:*`, and only then sets all hold keys atomically. Because Redis executes Lua scripts single-threaded and uninterrupted, race conditions are impossible.
- On payment confirmation, `booking-service` inserts into PostgreSQL `sold_seat(showtime_id, seat_code)` protected by a `UNIQUE` constraint — guaranteeing durability and correctness even if Redis is wiped.

### Consequences

- **Good**: Sub-millisecond atomic check-and-hold for multi-seat bookings without holding database row locks for 10 minutes.
- **Good**: Natural TTL expiration in Redis eliminates leaked holds on crashes; scheduled expiry job (`ShedLock`) marks corresponding `PENDING` DB bookings as `EXPIRED`.
- **Good**: `sold_seat` unique constraint provides an unbreakable ACID safety net.
- **Bad**: Redis must be configured with `--maxmemory-policy noeviction` and AOF persistence so active seat hold keys are never silently evicted under memory pressure.
- **Bad**: Requires cache rebuild of `seat:sold:{showtimeId}` from PostgreSQL on cold start or cache miss.
