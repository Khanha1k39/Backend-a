# 0008 — Observability Stack: Prometheus, Loki, Tempo, and OpenTelemetry

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

With 6 microservices communicating over REST, gRPC, Redis, PostgreSQL, MongoDB, and Kafka choreography Sagas, debugging a failed or slow booking requires correlating **metrics**, **structured logs**, and **distributed traces** across process boundaries — while still fitting inside a laptop's RAM alongside the application stack.

Which observability stack should we standardize on?

## Decision Drivers

- Unified single-pane UI with first-class **metric → trace → log** correlation via `traceId`.
- Vendor-neutral instrumentation using Spring Boot 3.4 defaults (Micrometer + OpenTelemetry OTLP + Spring Boot ECS structured logging).
- Low memory footprint (~1 GB total locally) so developers can run observability on-demand via a Docker Compose override (`docker-compose.observability.yml`).
- Provisioned-as-code dashboards, datasources, and alert rules stored in Git (`infra/observability/`).

## Considered Options

1. **ELK / OpenSearch + Jaeger + Prometheus** (heavyweight: Elasticsearch/Logstash alone exceeds 2–3 GB RAM).
2. **Commercial SaaS APM** (Datadog / New Relic — requires paid account and external keys, not self-contained offline).
3. **Grafana LGTM Stack (Prometheus + Loki + Promtail + Tempo + Grafana)** fed by Micrometer, OpenTelemetry OTLP, and Spring Boot 3.4 ECS JSON logs.

## Decision Outcome

Chosen option: **Grafana LGTM Stack (Prometheus + Loki + Promtail + Tempo + Grafana)** deployed via `docker-compose.observability.yml` (opt-in override) with all datasources, dashboards (`Cinema Overview`, `Booking Business`), and Prometheus alert rules provisioned as code.

- **Metrics**: Spring Actuator `/actuator/prometheus` scraped by Prometheus (exemplars enabled) + custom Micrometer business metrics (`booking_*`, `payment_*`, `notification_sent_total`, `outbox_pending`).
- **Logs**: Spring Boot 3.4 `logging.structured.format.console: ecs` scraped from Docker containers by Promtail (`docker_sd_configs`), extracting `service`/`level` labels and `traceId`/`spanId` structured metadata into Loki.
- **Traces**: `micrometer-tracing-bridge-otel` + `opentelemetry-exporter-otlp` exporting over OTLP/HTTP (`4318`) to Tempo.
- **Correlation**: Grafana Loki derived fields link `traceId` directly to Tempo; Tempo `tracesToLogsV2` jumps straight to correlated logs across all services for a trace.

### Consequences

- **Good**: Complete 3-pillar observability in ~1.15 GB RAM total, 100% open-source and self-contained offline.
- **Good**: Zero vendor lock-in in application code — services only speak standard Prometheus exposition, ECS JSON stdout, and OTLP.
- **Good**: Dashboards and alerts are version-controlled and ready immediately on `docker compose up` with zero manual UI clicks.
- **Bad**: Local single-node filesystem storage in Loki/Tempo is not horizontally scalable; in production (EKS), swap storage backends to S3/GCS or deploy via Grafana's Helm charts (`kube-prometheus-stack`, `loki-distributed`, `tempo-distributed`).
