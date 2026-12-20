# 0007 — gRPC for Booking-to-Cinema Synchronous Communication

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

On every seat-map view (`GET /api/bookings/showtimes/{id}/seats`) and every booking attempt (`POST /api/bookings`), `booking-service` must fetch authoritative showtime metadata, hall seat layout, and computed seat prices from `cinema-service`. This is the hottest synchronous internal call path in the system.

What protocol should `booking-service` use to call `cinema-service`?

## Decision Drivers

- Low serialization overhead and multiplexed HTTP/2 connections on the critical booking path.
- Strict compile-time schema contract shared across services via a dedicated module (`grpc-api`).
- Built-in deadline propagation and clear resilience boundaries (Resilience4j circuit breaker + retry + short layout cache fallback).
- Demonstrate polyglot/modern internal RPC alongside REST/OpenFeign (`cinema-service` → `movie-service`) and Kafka (async events).

## Considered Options

1. **REST over HTTP/1.1 with OpenFeign** (JSON).
2. **gRPC over HTTP/2 with Protocol Buffers** (`grpc-api/src/main/proto/showtime.proto`, `net.devh:grpc-spring-boot-starter`, port `9090`).
3. **Duplicate full showtime/seat catalogs via Kafka CDC/events** into `booking_db`.

## Decision Outcome

Chosen option: **gRPC (`net.devh` 3.1.0.RELEASE, port `9090`)** backed by the shared `grpc-api` Maven module, protected on the client side by a **2-second deadline**, **Resilience4j circuit breaker + retry**, and a **short showtime-layout cache fallback**.

### Consequences

- **Good**: Compact binary Protobuf payloads and persistent HTTP/2 multiplexing significantly lower latency and CPU cost on the high-QPS booking path.
- **Good**: Strong schema evolution guarantees via `showtime.proto`; breaking changes fail at compile time in `mvn verify`.
- **Good**: OpenTelemetry instrumentation propagates trace context transparently over gRPC metadata into Tempo.
- **Bad**: Slightly more build complexity (`protobuf-maven-plugin` code generation in `grpc-api`) and requires exposing a second container/Service port (`9090` alongside HTTP `8082`) in Helm and Docker Compose.
- **Bad**: Cannot be inspected with plain `curl` (requires `grpcurl` or Postman gRPC support).
