# Cinema Booking — DevOps, Observability & Deployment Guide

This guide covers local development with Docker Compose, the observability stack, Kubernetes deployment on Minikube via Helm, CI/CD pipelines, and AWS provisioning via Terraform.

## 1. Local Development (Docker Compose)

### Quick Start

```powershell
# Start core infrastructure + all 6 microservices + frontend (builds images)
./scripts/dev-up.ps1 -Build

# Start core + Observability stack (Prometheus, Grafana, Loki, Promtail, Tempo)
./scripts/dev-up.ps1 -Observability

# Start core + Observability + Kafka UI
./scripts/dev-up.ps1 -Observability -Tools

# Start only backing infrastructure (when running a service locally)
./scripts/dev-up.ps1 -InfraOnly

# Stop everything (add -Volumes to wipe databases/state)
./scripts/dev-down.ps1
./scripts/dev-down.ps1 -Volumes
```

Under the hood, `-Observability` runs:

```bash
docker compose -f docker-compose.yml -f docker-compose.observability.yml up -d
```

### Local Endpoints

| Service | URL | Credentials / Notes |
|---|---|---|
| Frontend | http://localhost:3000 | React + Vite via Nginx |
| API Gateway | http://localhost:8080 | Swagger UI on individual services `/swagger-ui.html` |
| Keycloak | http://localhost:8180 | Console: `admin`/`admin`; Realm `cinema` users: `user1`, `user2`, `staff`, `admin` (password = username) |
| Mailpit UI | http://localhost:8025 | Inspect confirmation/QR emails |
| Kafka UI (`-Tools`) | http://localhost:8090 | Topics: `booking.events`, `payment.events`, `*.DLT` |
| Grafana (`-Observability`) | http://localhost:3001 | `admin`/`admin` |
| Prometheus (`-Observability`) | http://localhost:9091 | Targets & alert rules |
| Loki (`-Observability`) | http://localhost:3100 | Structured JSON log store |
| Tempo (`-Observability`) | http://localhost:3200 | OTLP HTTP `4318`, gRPC `4317` |

### Getting an Access Token (CLI)

```powershell
$TOKEN = ./scripts/get-token.ps1 -Username user1
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/bookings/me

# Admin token
$ADMIN = ./scripts/get-token.ps1 -Username admin
```

---

## 2. Observability Stack

Files live in `docker-compose.observability.yml` and `infra/observability/**`.
Total memory budget is capped at ~1.15 GB so it comfortably runs alongside the core stack on a 14 GB laptop.

### Metrics (Prometheus)
- Scrapes `/actuator/prometheus` every 15s from all 6 Spring Boot services (`api-gateway:8080` through `notification-service:8085`).
- Exemplars enabled (`--enable-feature=exemplar-storage`) so latency spikes link directly to Tempo traces.
- Alert rules (`infra/observability/prometheus/alerts.yml`):
  - `ServiceDown` (`up == 0` for 1m)
  - `High5xxErrorRate` (> 5% over 5m for 2m)
  - `HighP95Latency` (p95 > 1s over 5m for 3m)
  - `CircuitBreakerOpen` (Resilience4j circuit breaker in `open` state for 1m)
  - `OutboxPendingHigh` (`outbox_pending > 50` for 2m)
  - `BookingSeatConflictSpike` (`rate(booking_seat_conflict_total[2m]) > 5/s` for 1m)

### Logs (Promtail + Loki)
- All Spring Boot services emit Spring Boot 3.4 ECS JSON logs (`logging.structured.format.console: ecs`) and carry the Docker label `logging=promtail`.
- Promtail discovers containers via `/var/run/docker.sock`, extracts low-cardinality labels (`service`, `level`), and indexes `traceId`, `spanId`, and `logger` as Loki structured metadata.

### Traces (OpenTelemetry -> Tempo)
- Services export spans via OTLP/HTTP (`http://tempo:4318/v1/traces`) with `TRACING_SAMPLING_PROBABILITY=1.0` locally.
- Trace context propagates across REST, OpenFeign, gRPC (`booking-service` -> `cinema-service`), and Kafka headers.

### Grafana Dashboards & Correlation
Grafana (`http://localhost:3001`, `admin/admin`) auto-provisions:
- **Datasources**: Prometheus, Loki (with `TraceID` derived fields linking straight to Tempo), Tempo (with `tracesToLogsV2` and `tracesToMetrics`).
- **Dashboards** (folder `Cinema Booking`):
  1. **Cinema Overview**: Service health, RPS per service, 5xx error rate, p95 latency, JVM heap usage, HikariCP active/pending/max connections, Resilience4j circuit breaker status.
  2. **Booking Business**: Bookings created/confirmed/expired/cancelled, seats currently held gauge, seat conflict rate, payments succeeded vs. failed, outbox pending gauge, notifications sent by type.

---

## 3. Kubernetes Deployment (Minikube + Helm)

Two charts exist under `infra/helm/`:
- `infra/helm/cinema-infra/` — PostgreSQL (with `init.sql` ConfigMap), Redis, Kafka (KRaft), Keycloak (with `realm-cinema.json` ConfigMap + Ingress), MongoDB, Mailpit, and optional Elasticsearch (`elasticsearch.enabled=true`).
- `infra/helm/cinema/` — Generic templated Deployment, Service, ConfigMap, Secret, HPA (`api-gateway` & `booking-service` at 70% CPU), PDB, and Ingress (`cinema.localhost` + `api.cinema.localhost` with WebSocket support and optional cert-manager TLS).

### Deploy on Minikube

```powershell
# PowerShell (Windows)
./scripts/k8s-deploy.ps1

# Optional flags: skip image rebuild or disable Elasticsearch to save RAM
./scripts/k8s-deploy.ps1 -SkipBuild -DisableElasticsearch
```

```bash
# Bash (Linux / macOS)
./scripts/k8s-deploy.sh
./scripts/k8s-deploy.sh --skip-build --disable-es
```

Add hosts entries (Windows `C:\Windows\System32\drivers\etc\hosts` or Linux `/etc/hosts`):

```text
<minikube-ip> cinema.localhost api.cinema.localhost auth.cinema.localhost
```

> On Windows with Docker driver, run `minikube tunnel` in an elevated terminal and point the hosts entries to `127.0.0.1`.

### Optional TLS with cert-manager

See `infra/k8s/cert-manager/README.md` for installing cert-manager and applying either `cinema-selfsigned` (local Minikube) or `letsencrypt-staging` / `letsencrypt-prod` (public cluster).

### Teardown

```powershell
./scripts/k8s-destroy.ps1          # keeps PVCs/namespace
./scripts/k8s-destroy.ps1 -Purge   # removes PVCs and cinema namespace
```

---

## 4. CI/CD (GitHub Actions)

Workflows live in `.github/workflows/`:

### `ci.yml` (PRs & Pushes to `main`/`develop`)
1. **backend**: JDK 21 + Maven cache → `mvn -B -ntp verify` (unit tests + Testcontainers ITs) → upload JaCoCo reports → optional SonarCloud scan.
2. **frontend**: Node 20 + npm cache → `npm ci` → lint → `npm run build`.
3. **trivy-fs**: Trivy filesystem scan (vulnerabilities, secrets, IaC misconfigs) → SARIF upload to GitHub Security tab.
4. **helm-lint**: `helm lint` and `helm template` dry-run on both `cinema-infra` and `cinema`.

### `cd.yml` (Pushes to `main`, semver tags `v*.*.*`, or manual dispatch)
1. **build-and-push**: Matrix builds all 7 Docker images using Buildx GHA cache and pushes to `ghcr.io/<owner>/cinema-<service>` with `sha-<short>` and semver tags, followed by a Trivy image scan.
2. **deploy-staging**: Deploys to `cinema-staging` namespace via `helm upgrade --install --atomic`.
3. **deploy-production**: Triggered on `v*.*.*` tags (or manual dispatch with `deploy_production=true`) inside the `production` GitHub Environment (configure required reviewers for manual approval).

### Required GitHub Secrets & Environments

| Scope | Name | Required? | Purpose |
|---|---|---|---|
| Repository Secret | `SONAR_TOKEN` | Optional | Enables SonarCloud scan in `ci.yml` |
| Repository Variable | `SONAR_PROJECT_KEY` | Optional | Overrides default `<owner>_cinema-booking` |
| Repository Variable | `SONAR_ORGANIZATION` | Optional | Overrides default `cinema-booking` |
| Environment `staging` Secret | `KUBECONFIG` | Optional* | Base64-encoded kubeconfig for staging cluster |
| Environment `production` Secret | `KUBECONFIG` | Optional* | Base64-encoded kubeconfig for production cluster |
| Built-in | `GITHUB_TOKEN` | Automatic | Used for GHCR pushes and SARIF uploads |

\* If `KUBECONFIG` is not set, deploy jobs log a notice and skip cleanly so image builds still succeed.

Configure manual approval for production under **Settings → Environments → `production` → Required reviewers**.

---

## 5. AWS Infrastructure (Terraform)

Located in `infra/terraform/aws/`. Provisions VPC, EKS (managed node group + core add-ons), ECR repos, RDS PostgreSQL 16, ElastiCache Redis 7.1, and optional MSK (`enable_msk = true`).

```bash
cd infra/terraform/aws
cp terraform.tfvars.example terraform.tfvars
terraform init
terraform validate
terraform plan
terraform apply
```

See `infra/terraform/aws/README.md` for remote S3 + DynamoDB state backend bootstrap and teardown steps.

---

## 6. Load Testing (k6)

See `load-test/README.md` for running `seat-race.js` (1000-VU double-booking proof), `browse.js`, and `booking-flow.js` via `grafana/k6` in Docker.
