# Architecture Decision Records (ADRs)

This directory documents key architectural decisions for **Cinema Booking** using the [MADR](https://adr.github.io/madr/) format.

| ADR | Title | Status |
|---|---|---|
| [0001](0001-microservices-and-database-per-service.md) | Microservices Architecture with Database-per-Service | Accepted |
| [0002](0002-kafka-over-rabbitmq.md) | Apache Kafka (KRaft) over RabbitMQ for Domain Events | Accepted |
| [0003](0003-saga-choreography-and-transactional-outbox.md) | Saga Choreography with Transactional Outbox & Idempotent Inbox | Accepted |
| [0004](0004-redis-lua-seat-hold-and-db-unique-constraint.md) | Redis Lua Atomic Seat Hold with Database Unique Constraint | Accepted |
| [0005](0005-keycloak-oauth2-oidc.md) | Keycloak OAuth2/OIDC with Defense-in-Depth Resource Servers | Accepted |
| [0006](0006-no-service-registry-dns-and-k8s-services.md) | No Service Registry (Docker DNS and Kubernetes Services) | Accepted |
| [0007](0007-grpc-for-booking-to-cinema.md) | gRPC for Booking-to-Cinema Synchronous Communication | Accepted |
| [0008](0008-observability-stack-prometheus-loki-tempo-otel.md) | Observability Stack: Prometheus, Loki, Tempo, and OpenTelemetry | Accepted |
