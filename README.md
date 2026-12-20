# 🎬 Cinema Booking — Microservices Backend, Frontend & DevOps Platform

Hệ thống đặt vé xem phim theo kiến trúc **Microservices** với **Java 21, Spring Boot 3.4, Spring Cloud 2024**, đi kèm **Frontend React/TypeScript** và bộ **DevOps + Observability** đầy đủ (Docker Compose, Kubernetes + Helm, GitHub Actions CI/CD, Terraform AWS, Prometheus/Grafana/Loki/Tempo, k6 Load Test).

Dự án tập trung giải quyết các bài toán backend thực tế thường được hỏi trong phỏng vấn (2–3 năm kinh nghiệm): **chống bán trùng ghế ở tải cao, giao dịch phân tán Saga + Transactional Outbox/Inbox, Idempotency, Virtual Queue cho suất chiếu hot, giao tiếp gRPC + Kafka + WebSocket STOMP realtime, bảo mật OAuth2/OIDC Keycloak và giám sát phân tán**.

---

## 1. Kiến trúc hệ thống

```mermaid
flowchart LR
    UI["React SPA (:3000)"] --> GW["API Gateway (:8080)<br/>JWT · Redis Rate Limit · Circuit Breaker"]
    UI -. "STOMP WebSocket" .-> GW
    GW --> KC["Keycloak (:8180)<br/>OAuth2 / OIDC"]
    GW --> MV["movie-service (:8081)"]
    GW --> CN["cinema-service (:8082 / gRPC :9090)"]
    GW --> BK["booking-service (:8083)"]
    GW --> PM["payment-service (:8084)"]
    GW --> NT["notification-service (:8085)"]

    CN -- "OpenFeign + Resilience4j" --> MV
    BK -- "gRPC + Resilience4j + Caffeine" --> CN

    MV --> PG1[(movie_db)]
    MV --> R[(Redis 7)]
    MV --> ES[(Elasticsearch 8)]
    CN --> PG2[(cinema_db)]
    BK --> PG3[(booking_db)]
    BK --> R
    PM --> PG4[(payment_db)]
    NT --> MG[(MongoDB 7)]
    NT --> MP["Mailpit SMTP (:8025)"]

    BK -- "Outbox -> Kafka" --> K[(Apache Kafka 3.8)]
    PM -- "Outbox -> Kafka" --> K
    K --> BK
    K --> PM
    K --> NT
```

### Luồng đặt vé (Saga Choreography + Transactional Outbox)

```mermaid
sequenceDiagram
    participant U as User / React SPA
    participant B as booking-service
    participant R as Redis (Lua + Pub/Sub)
    participant P as payment-service
    participant K as Kafka
    participant N as notification-service

    U->>B: POST /api/bookings (Idempotency-Key, [X-Queue-Token])
    B->>R: Lua hold_seats (atomic N ghế, TTL 10 phút)
    B->>B: Tx: lưu booking PENDING + outbox BookingCreated
    B-->>U: 201 Created + broadcast STOMP seat HELD
    B->>K: OutboxRelay -> booking.events (BookingCreated)
    K->>P: Tạo payment PENDING (InboxGuard idempotent)
    U->>P: POST /api/payments/booking/{id}/checkout (Idempotency-Key)
    P-->>U: 202 PROCESSING (mock provider gửi webhook có HMAC-SHA256)
    P->>P: Verify HMAC + dedup -> Tx: SUCCEEDED + outbox PaymentSucceeded
    P->>K: OutboxRelay -> payment.events (PaymentSucceeded)
    K->>B: Tx: insert sold_seat (UNIQUE) + CONFIRMED + outbox BookingConfirmed
    B->>R: Lua confirm_seats + broadcast STOMP seat SOLD
    B->>K: OutboxRelay -> booking.events (BookingConfirmed)
    K->>N: Render email vé HTML + QR PNG (ZXing) -> Mailpit + lưu MongoDB
    Note over B,P: Thanh toán lỗi -> PaymentFailed -> CANCELLED + nhả ghế.<br/>Hết 10 phút (ShedLock) -> EXPIRED.<br/>Thanh toán trễ sau khi EXPIRED -> RefundRequested -> PaymentRefunded.
```

---

## 2. Chạy toàn bộ hệ thống bằng 1 lệnh

**Yêu cầu:** Docker Desktop (tối thiểu ~6 GB RAM cấp cho Docker). Không cần cài JDK hay Maven trên máy host.

```powershell
# 1. Khởi chạy toàn bộ hạ tầng + 6 microservices + frontend
docker compose up -d --build

# 2. (Tuỳ chọn) Bật thêm Observability (Prometheus, Grafana, Loki, Promtail, Tempo)
./scripts/dev-up.ps1 -Observability

# Tắt hệ thống
./scripts/dev-down.ps1
```

### Đường dẫn truy cập & Tài khoản demo

| Thành phần | URL | Tài khoản / Ghi chú |
|---|---|---|
| **Frontend Web App** | http://localhost:3000 | Xem phim, chọn ghế realtime, phòng chờ ảo suất hot, thanh toán, xem vé QR, Admin/Staff |
| **API Gateway + Swagger gộp** | http://localhost:8080/swagger-ui.html | Gom OpenAPI docs của cả 5 microservice |
| **Keycloak (OAuth2 / OIDC)** | http://localhost:8180 | Admin console: `admin` / `admin` · Realm `cinema` |
| **Mailpit (hộp thư vé + QR)** | http://localhost:8025 | Xem email xác nhận vé HTML + mã QR PNG |
| **Grafana** *(khi bật Observability)* | http://localhost:3001 | `admin` / `admin` · Sẵn dashboard *Cinema Overview* & *Booking Business* |
| **Prometheus** *(khi bật Observability)* | http://localhost:9091 | Targets `/actuator/prometheus` + 6 alert rules |

**Tài khoản người dùng trong Keycloak (realm `cinema`):**
- Khách hàng: `user1` / `user1`, `user2` / `user2` (role `USER`)
- Nhân viên soát vé (Check-in QR): `staff` / `staff` (role `STAFF`)
- Quản trị viên (Dashboard, tạo phim/suất chiếu): `admin` / `admin` (role `ADMIN`, `USER`)

---

## 3. Các kỹ thuật Backend & DevOps đã triển khai

| Nhóm | Kỹ thuật & Vị trí trong code |
|---|---|
| **Concurrency & Anti-Oversell** | • **Redis Lua Scripts** giữ/nhả/xác nhận nhiều ghế atomic ([hold_seats.lua](booking-service/src/main/resources/redis/hold_seats.lua))<br>• **PostgreSQL `UNIQUE(showtime_id, seat_code)`** trên bảng `sold_seat` làm chốt chặn cuối cùng<br>• **Optimistic Locking (`@Version`)** chống xung đột giữa job hết hạn và luồng thanh toán<br>• **Virtual Queue** bằng Redis `ZSET` + **ShedLock** điều tiết suất chiếu hot |
| **Distributed Transactions** | • **Saga Choreography** với bước bù trừ hoàn tiền (`RefundRequested` → `PaymentRefunded`)<br>• **Transactional Outbox** (`FOR UPDATE SKIP LOCKED`, đa replica) & **Idempotent Consumer / Inbox** trong `common-lib`<br>• **Idempotency-Key** cho `POST /api/bookings` (Redis) và `POST /api/payments/.../checkout` (PostgreSQL + SHA-256 fingerprint, trả `422` nếu đổi payload) |
| **Communication & Realtime** | • **gRPC + Protobuf** (`booking-service` → `cinema-service`, deadline 2s, Resilience4j CircuitBreaker + Retry + Caffeine fallback)<br>• **OpenFeign + Resilience4j** (`cinema-service` → `movie-service`)<br>• **Apache Kafka (KRaft)** với Retry Exponential Backoff + Dead Letter Topic (`.DLT`)<br>• **WebSocket STOMP** + **Redis Pub/Sub** cập nhật sơ đồ ghế realtime đa replica |
| **Performance & Caching** | • **Spring Cache + Redis**: random TTL jitter (chống cache avalanche), negative TTL ngắn (chống penetration), `sync=true` (chống stampede)<br>• **Elasticsearch 8** full-text search (đồng bộ `@TransactionalEventListener(AFTER_COMMIT)`, tự fallback sang PostgreSQL `ILIKE`)<br>• **Java 21 Virtual Threads** bật trên toàn bộ service |
| **Security** | • **Keycloak OAuth2 / OIDC (PKCE S256)** + Spring Security Resource Server ở cả Gateway lẫn từng service<br>• **RBAC** (`USER` / `STAFF` / `ADMIN`)<br>• **HMAC-SHA256** (so sánh constant-time) xác thực webhook thanh toán |
| **Testing** | • **JUnit 5 + Mockito** unit tests across all modules<br>• **Testcontainers** integration tests (PostgreSQL, Redis, Kafka, MongoDB, Mailpit — gồm test **50 luồng cùng tranh 1 ghế**)<br>• **Spring Cloud Contract** (Producer `movie-service` ↔ Consumer StubRunner `cinema-service`)<br>• **WireMock** integration tests cho `api-gateway`<br>• **k6 Load Tests** (`seat-race.js`, `browse.js`, `booking-flow.js`) |
| **DevOps & Observability** | • Multi-stage layered JAR **Dockerfile** (non-root)<br>• **Kubernetes Helm Charts** (`infra/helm/cinema` + `infra/helm/cinema-infra`), **HPA**, **PDB**, Ingress-NGINX, **cert-manager**<br>• **GitHub Actions** CI (verify, JaCoCo, SonarCloud, Trivy, helm lint) & CD (GHCR, Trivy image scan, Helm staging/production)<br>• **Terraform AWS** (`infra/terraform/aws`: VPC, EKS, ECR, RDS, ElastiCache, MSK)<br>• **Prometheus + Grafana + Loki/Promtail (ECS JSON logs) + OpenTelemetry/Tempo** với liên kết `traceId` ↔ logs |

---

## 4. Kết quả kiểm thử & Load Test (k6)

### Chạy toàn bộ test (Unit + Integration + Contract)
```powershell
# Chạy bằng Docker (không cần cài JDK/Maven local)
./scripts/mvn-docker.ps1 -Modules "movie-service,cinema-service,booking-service,payment-service,notification-service,api-gateway" -Goals "verify"
```

Tất cả các module đều pass 100%:
- `movie-service`: 11 unit/contract tests + 4 Testcontainers ITs (PostgreSQL + Redis)
- `cinema-service`: 5 unit/gRPC tests + 5 ITs (PostgreSQL Testcontainers + gRPC + Spring Cloud Contract StubRunner)
- `booking-service`: 26 unit tests + 6 Testcontainers ITs (PostgreSQL + Redis + Kafka: **50-thread seat race**, full Saga, expiry, idempotency, virtual queue, DB unique constraint compensation)
- `payment-service`: 13 unit tests + Testcontainers IT (PostgreSQL + Kafka)
- `notification-service`: 8 unit tests + Testcontainers IT (MongoDB + Kafka + Mailpit)
- `api-gateway`: 8 unit tests + 8 WireMock ITs

### Kết quả k6 Load Test thực tế — 1.000 VUs cùng tranh 1 ghế (`load-test/seat-race.js`)

Chạy thực tế trên Docker Desktop local (1 instance `booking-service`, giới hạn 512 MB RAM):

```powershell
docker run --rm --add-host=host.docker.internal:host-gateway `
  -v ${PWD}\load-test:/scripts:ro `
  -e VUS=1000 -e BASE_URL=http://host.docker.internal:8083 `
  -e KEYCLOAK_URL=http://host.docker.internal:8180 `
  -e SHOWTIME_ID=1 -e SEAT_CODE=D5 `
  grafana/k6 run /scripts/seat-race.js
```

| Chỉ số | Kết quả thực đo | Kỳ vọng |
|---|---|---|
| Concurrent VUs | **1,000** | 1,000 |
| `201 Created` | **1** | 1 |
| `409 Conflict` | **999** | 999 |
| `5xx` / lỗi khác | **0** | 0 |
| Double Booking (bán trùng ghế) | **0** | 0 |
| Verdict | **PASS** | PASS |

---

## 5. Cấu trúc thư mục & Tài liệu

```text
cinema-booking/
├── common-lib/              # EventEnvelope, Outbox/Inbox, Kafka DLT, Keycloak JWT, ProblemDetail, CorrelationId
├── grpc-api/                # showtime.proto & generated gRPC stubs
├── api-gateway/             # Spring Cloud Gateway (:8080)
├── movie-service/           # Phim, Redis cache, Elasticsearch, SCC Producer (:8081)
├── cinema-service/          # Rạp, phòng, ghế, suất chiếu, OpenFeign, gRPC Server, SCC Consumer (:8082 / :9090)
├── booking-service/         # Giữ ghế Redis Lua, Saga, Outbox, ShedLock, WebSocket STOMP, Virtual Queue (:8083)
├── payment-service/         # Checkout, Idempotency-Key, Mock Provider + HMAC Webhook, Refund Saga (:8084)
├── notification-service/    # MongoDB, Kafka @RetryableTopic, Thymeleaf HTML Email + ZXing QR (:8085)
├── frontend/                # React 18 + Vite + TypeScript + Tailwind + Keycloak + STOMP (:3000)
├── infra/
│   ├── helm/                # Helm charts (cinema + cinema-infra) cho Minikube / K8s
│   ├── k8s/cert-manager/    # ClusterIssuers (self-signed & Let's Encrypt)
│   ├── observability/       # Prometheus + alerts, Grafana dashboards, Loki, Promtail, Tempo
│   ├── terraform/aws/       # IaC AWS (VPC, EKS, ECR, RDS, ElastiCache, MSK)
│   ├── keycloak/            # Realm cinema pre-configured
│   └── postgres/            # Database-per-service init script
├── load-test/               # k6 scripts (seat-race, browse, booking-flow)
├── scripts/                 # dev-up, dev-down, k8s-deploy, k8s-destroy, get-token, mvn-docker
├── docs/
│   ├── SPEC.md              # Bản thiết kế kỹ thuật tổng thể
│   ├── devops.md            # Hướng dẫn vận hành Compose, Observability, K8s/Minikube, CI/CD, Terraform
│   └── adr/                 # 8 Architecture Decision Records (MADR) giải thích "tại sao"
└── .github/workflows/       # CI (verify, JaCoCo, SonarCloud, Trivy, Helm) & CD (GHCR, Helm deploy)
```

### Đọc thêm
- [docs/SPEC.md](docs/SPEC.md) — Hợp đồng API, Kafka events, Redis keys, DB schema
- [docs/devops.md](docs/devops.md) — Hướng dẫn triển khai Kubernetes (Minikube), Observability, CI/CD và Terraform
- [docs/adr/README.md](docs/adr/README.md) — 8 quyết định kiến trúc (Microservices, Kafka vs RabbitMQ, Saga + Outbox, Redis Lua + DB Unique, Keycloak, Service Discovery, gRPC, LGTM/OTel)
- [load-test/README.md](load-test/README.md) — Hướng dẫn chạy k6 load tests
