# Cinema Booking – Implementation Spec (single source of truth)

This document is the contract every module MUST follow. If you need to deviate, document it in
`docs/adr/` and keep all other modules consistent.

## 0. Global conventions

| Item | Value |
|---|---|
| Root | `D:\cinema-booking` (monorepo) |
| Java | 21 (use records, `var`, virtual threads: `spring.threads.virtual.enabled=true`) |
| Spring Boot | **3.4.1** |
| Spring Cloud | **2024.0.0** |
| Build | Maven multi-module, groupId `com.cinema`, version `0.1.0-SNAPSHOT` |
| Base package | `com.cinema.<service>` e.g. `com.cinema.booking` |
| Package layout | hexagonal-lite: `api` (controllers, DTOs), `application` (use cases/services), `domain` (entities, domain logic), `infrastructure` (persistence, kafka, redis, grpc, clients), `config` |
| DB migrations | Flyway, `src/main/resources/db/migration/V1__init.sql` ... ; `spring.jpa.hibernate.ddl-auto=validate` |
| Errors | RFC 7807 `ProblemDetail` (handled by `common-lib`) |
| Money | `BigDecimal`, currency `VND` |
| Time | `Instant` in UTC in DB/events (`timestamptz`), ISO-8601 in JSON |
| IDs | movies/cinemas/halls/seats/showtimes: `Long` (bigserial). bookings/payments/notifications: `UUID` |
| Tests | Unit: `*Test` (surefire). Integration: `*IT` (failsafe) with **Testcontainers**. `mvn verify` runs both. |
| API docs | springdoc-openapi (`/v3/api-docs`, `/swagger-ui.html`) in every service |
| Lombok | allowed (version managed in parent) but prefer records for DTOs |

### Build without local JDK/Maven (machine only has Java 8)
```powershell
docker run --rm -v D:\cinema-booking:/workspace -v cinema-m2:/root/.m2 -w /workspace maven:3.9-eclipse-temurin-21 mvn -B -pl <module> -am verify
```
Testcontainers inside that container needs:
`-v //var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`

## 1. Modules & ports

| Module | HTTP port | Other | DB / store |
|---|---|---|---|
| `common-lib` | – | auto-configs (security, errors, outbox, inbox, kafka, correlation id) | – |
| `grpc-api` | – | `showtime.proto` + generated stubs | – |
| `api-gateway` | 8080 | Spring Cloud Gateway (reactive) | Redis (rate limit) |
| `movie-service` | 8081 | | Postgres `movie_db`, Redis cache, Elasticsearch |
| `cinema-service` | 8082 | gRPC **9090** | Postgres `cinema_db` |
| `booking-service` | 8083 | WebSocket STOMP `/ws/bookings` | Postgres `booking_db`, Redis |
| `payment-service` | 8084 | | Postgres `payment_db` |
| `notification-service` | 8085 | | MongoDB `notification_db`, SMTP (Mailpit) |
| `frontend` | 3000 | React + Vite, served by nginx | – |

Infra (docker compose host ports): Postgres 5432, Redis 6379, Kafka 9092 (internal `kafka:29092`),
Kafka UI 8090, Keycloak 8180, Elasticsearch 9200, MongoDB 27017, Mailpit UI 8025 / SMTP 1025,
Prometheus 9091, Grafana 3001, Loki 3100, Tempo 3200 (OTLP http 4318).

No service registry: discovery via Docker DNS / Kubernetes Services (see ADR).

## 2. Environment variables (all with localhost defaults in `application.yml`)

Common to every Spring service:
```
DB_HOST(localhost) DB_PORT(5432) DB_NAME DB_USER DB_PASSWORD
REDIS_HOST(localhost) REDIS_PORT(6379)
KAFKA_BOOTSTRAP_SERVERS(localhost:9092)
KEYCLOAK_ISSUER(http://localhost:8180/realms/cinema)
KEYCLOAK_JWK_SET_URI(http://localhost:8180/realms/cinema/protocol/openid-connect/certs)
OTLP_TRACING_ENDPOINT(http://localhost:4318/v1/traces)
TRACING_SAMPLING_PROBABILITY(1.0)
```
Per service:
```
movie-service:        ES_ENABLED(true) ELASTICSEARCH_URIS(http://localhost:9200)
cinema-service:       MOVIE_SERVICE_URL(http://localhost:8081) GRPC_PORT(9090)
booking-service:      CINEMA_GRPC_HOST(localhost) CINEMA_GRPC_PORT(9090) BOOKING_HOLD_TTL_SECONDS(600)
                      QUEUE_ADMIT_PER_SECOND(20)
payment-service:      PAYMENT_WEBHOOK_SECRET(change-me-webhook-secret) PAYMENT_WEBHOOK_URL(http://localhost:8084/api/payments/webhook)
                      PAYMENT_PROVIDER_DELAY_MS(1500)
notification-service: MONGODB_URI(mongodb://localhost:27017/notification_db) MAIL_HOST(localhost) MAIL_PORT(1025)
api-gateway:          MOVIE_URL CINEMA_URL BOOKING_URL PAYMENT_URL NOTIFICATION_URL (http://localhost:808x)
                      BOOKING_WS_URL(ws://localhost:8083) CORS_ALLOWED_ORIGINS(http://localhost:3000)
```
DB credentials (database-per-service, one Postgres instance locally):
`movie_db/movie/movie`, `cinema_db/cinema/cinema`, `booking_db/booking/booking`, `payment_db/payment/payment`, `keycloak_db/keycloak/keycloak`.

Actuator on the same port: expose `health,info,prometheus,metrics`; enable
`management.endpoint.health.probes.enabled=true`; `management.metrics.tags.application=${spring.application.name}`.
Tracing: `micrometer-tracing-bridge-otel` + `opentelemetry-exporter-otlp`, `management.otlp.tracing.endpoint=${OTLP_TRACING_ENDPOINT}`.
Logging: Spring Boot 3.4 structured logs: `logging.structured.format.console: ecs` (JSON to stdout; collected by Promtail -> Loki).

## 3. Security (Keycloak)

- Realm `cinema`. Public client `cinema-web` (PKCE S256), redirect `http://localhost:3000/*`, web origin `http://localhost:3000`.
- Realm roles: `USER`, `STAFF`, `ADMIN`. Demo users: `user1/user1` (USER), `user2/user2` (USER), `staff/staff` (STAFF), `admin/admin` (ADMIN, USER). All have email `<username>@cinema.local`.
- Keycloak runs with `KC_HOSTNAME=http://localhost:8180` so the token issuer is always `http://localhost:8180/realms/cinema`; services fetch JWKS from the internal URL (`http://keycloak:8080/...`) and validate the issuer against `KEYCLOAK_ISSUER`.
- Every servlet service is a **resource server** (defense in depth) via `common-lib` auto-config:
  roles from `realm_access.roles` -> `ROLE_<role>`. Helper `CurrentUser` gives `userId` (= `sub`), `email`, `username`.
- Public endpoints (no token): `GET /api/movies/**`, `GET /api/cinemas/**`, `GET /api/showtimes/**`,
  `GET /api/bookings/showtimes/*/seats`, `POST /api/payments/webhook`, `/ws/**`, `/actuator/**`, `/v3/api-docs/**`, `/swagger-ui/**`.
  Each service declares its public paths with property `app.security.public-paths` (list of Ant patterns, optionally prefixed by `GET:`).

## 4. Kafka

Messages are JSON strings (`StringSerializer`) wrapping `EventEnvelope` from `common-lib`:
```json
{ "eventId": "uuid", "eventType": "BookingCreated", "aggregateId": "<bookingId>", "occurredAt": "...", "payload": { ... } }
```
Kafka key = `aggregateId` (bookingId) so all events of one booking stay ordered in one partition.

| Topic | Producer | Event types | Consumers |
|---|---|---|---|
| `booking.events` | booking-service (outbox) | `BookingCreated`, `BookingConfirmed`, `BookingCancelled`, `BookingExpired`, `RefundRequested` | payment, notification |
| `payment.events` | payment-service (outbox) | `PaymentSucceeded`, `PaymentFailed`, `PaymentRefunded` | booking, notification |
| `<topic>.DLT` | error handler | failed records after retries | ops |

Payload records live in `com.cinema.common.event` (common-lib). Consumers MUST be idempotent via the
`InboxGuard` (`processed_event` table, or Mongo unique index in notification-service).

### Saga (choreography, booking-service owns the state machine)
```
PENDING --PaymentSucceeded--> CONFIRMED  (seats -> sold, BookingConfirmed)
PENDING --PaymentFailed-----> CANCELLED  (release seats, BookingCancelled)   [compensation]
PENDING --user cancel-------> CANCELLED  (release seats, BookingCancelled)
PENDING --TTL passed--------> EXPIRED    (release seats, BookingExpired) -> payment cancels pending payment
EXPIRED/CANCELLED --PaymentSucceeded (late)--> RefundRequested -> payment refunds -> PaymentRefunded [compensation]
```

## 5. Shared tables (Flyway in each service that uses them)

```sql
CREATE TABLE outbox_event (
  id            UUID PRIMARY KEY,
  aggregate_id  VARCHAR(100) NOT NULL,
  event_type    VARCHAR(100) NOT NULL,
  topic         VARCHAR(200) NOT NULL,
  payload       TEXT NOT NULL,            -- full EventEnvelope JSON
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at  TIMESTAMPTZ
);
CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;

CREATE TABLE processed_event (
  event_id      UUID PRIMARY KEY,
  processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ShedLock (only services with @Scheduled jobs that must run on one replica)
CREATE TABLE shedlock (name VARCHAR(64) PRIMARY KEY, lock_until TIMESTAMPTZ NOT NULL,
  locked_at TIMESTAMPTZ NOT NULL, locked_by VARCHAR(255) NOT NULL);
```
`common-lib` provides `OutboxWriter` (insert in the current transaction via JdbcTemplate),
`OutboxRelay` (`@Scheduled`, `FOR UPDATE SKIP LOCKED`, multi-replica safe), `InboxGuard`.
Enable with `app.outbox.enabled=true` / `app.inbox.enabled=true`.

## 6. REST APIs (through gateway `http://localhost:8080`)

### movie-service
- `GET /api/movies?status=NOW_SHOWING|COMING_SOON&genre=&page=0&size=12` -> `Page<MovieDto>` (Spring `PagedModel` JSON: `content`, `page{size,number,totalElements,totalPages}`)
- `GET /api/movies/{id}` -> `MovieDto`
- `GET /api/movies/search?q=` -> `List<MovieDto>` (Elasticsearch full-text, fallback to DB `ILIKE` if ES disabled/down)
- `GET /api/movies/genres` -> `List<String>`
- `POST /api/movies`, `PUT /api/movies/{id}`, `DELETE /api/movies/{id}` (ADMIN)
- `MovieDto { id, title, description, durationMinutes, genres[], director, cast[], releaseDate, posterUrl, trailerUrl, rating, ageRating, status }`

### cinema-service
- `GET /api/cinemas` -> `[{id,name,address,city}]`
- `GET /api/cinemas/{id}/halls` -> `[{id,name,rows,cols,seatCount}]`
- `GET /api/showtimes?movieId=&cinemaId=&date=YYYY-MM-DD` -> `[ShowtimeDto]`
- `GET /api/showtimes/{id}` -> `ShowtimeDetailDto` (= ShowtimeDto + `seats: [{code,row,number,type,price}]`)
- `POST /api/showtimes` (ADMIN) `{movieId, hallId, startTime, basePrice, hot}` -> validates movie via **OpenFeign** call to movie-service (Resilience4j circuit breaker) and hall time overlap.
- `PATCH /api/showtimes/{id}/hot?value=true` (ADMIN)
- `ShowtimeDto { id, movieId, movieTitle, posterUrl, cinemaId, cinemaName, hallId, hallName, startTime, endTime, basePrice, hot }`
- Seat types & price multiplier: `STANDARD 1.0`, `VIP 1.5`, `COUPLE 2.0` (price = basePrice * multiplier, scale 0).

### booking-service
- `GET /api/bookings/showtimes/{showtimeId}/seats` (public) -> `{ showtime: ShowtimeDto, holdTtlSeconds, seats: [{code,row,number,type,price,status: AVAILABLE|HELD|SOLD}] }`
- `POST /api/bookings` header `Idempotency-Key` (required), `X-Queue-Token` (required when showtime is hot)
  body `{ showtimeId, seatCodes: ["A5","A6"] }` -> `201 BookingDto` (status PENDING). `409` if any seat unavailable (body lists `unavailableSeats`).
- `GET /api/bookings/me` -> `List<BookingDto>` ; `GET /api/bookings/{id}` (owner or ADMIN/STAFF)
- `POST /api/bookings/{id}/cancel` (owner, only PENDING)
- `GET /api/bookings` (ADMIN/STAFF, paged) ; `GET /api/bookings/stats` (ADMIN) -> counts by status, revenue
- Virtual queue (hot showtimes): `POST /api/bookings/queue/{showtimeId}/join` -> `{token, position, admitted}` ; `GET /api/bookings/queue/{showtimeId}/status?token=` -> `{position, admitted, estimatedWaitSeconds}`
- `POST /api/bookings/tickets/{ticketCode}/check-in` (STAFF/ADMIN) -> marks CONFIRMED booking as CHECKED_IN
- `BookingDto { id, userId, showtimeId, movieTitle, cinemaName, hallName, startTime, seats:[{code,type,price}], totalAmount, currency, status, expiresAt, ticketCode, createdAt }`
- Status: `PENDING, CONFIRMED, CANCELLED, EXPIRED, CHECKED_IN`
- WebSocket STOMP endpoint `/ws/bookings` (plain WebSocket, no SockJS). Topic `/topic/showtimes/{showtimeId}/seats`
  message `{ showtimeId, seatCodes: [...], status: HELD|AVAILABLE|SOLD }`. Multi-replica fan-out via Redis pub/sub channel `seat-updates`.

### payment-service
- `GET /api/payments/booking/{bookingId}` (owner) -> `PaymentDto { id, bookingId, userId, amount, currency, status, provider, transactionRef, failureReason, createdAt, updatedAt }`
- `POST /api/payments/booking/{bookingId}/checkout` header `Idempotency-Key` (required) body `{ method: "MOCK_CARD", simulate: "SUCCESS"|"FAIL" }`
  -> `202 PaymentDto` (status PROCESSING). Same key + same body -> same response; same key + different body -> `422`.
  The mock provider then calls `POST /api/payments/webhook` asynchronously after `PAYMENT_PROVIDER_DELAY_MS`.
- `POST /api/payments/webhook` (public) header `X-Signature: hex(HMAC_SHA256(body, PAYMENT_WEBHOOK_SECRET))`
  body `{ transactionRef, bookingId, status: "SUCCESS"|"FAILED", reason }` -> idempotent by `transactionRef`.
- Status: `PENDING, PROCESSING, SUCCEEDED, FAILED, CANCELLED, REFUNDED`

### notification-service
- `GET /api/notifications/me` -> `[{id, type, subject, channel, status, createdAt}]`
- Emails (HTML via Thymeleaf) to Mailpit: booking confirmed (with QR code PNG of `ticketCode`, zxing), cancelled, expired, refunded.

## 7. gRPC (`grpc-api/src/main/proto/showtime.proto`)
cinema-service = server (port 9090), booking-service = client (Resilience4j circuit breaker + retry + deadline 2s,
short Redis/Caffeine cache of showtime layout as fallback). Library: `net.devh` grpc-spring-boot-starter 3.1.0.RELEASE.

## 8. Redis keys (booking-service)
| Key | Type | Meaning |
|---|---|---|
| `seat:hold:{showtimeId}:{seatCode}` | string = bookingId, `EX holdTtl` | seat held |
| `seat:sold:{showtimeId}` | set of seatCodes | sold seats (rebuilt from DB `sold_seat` on miss) |
| `queue:{showtimeId}` | zset token->joinTimestamp | waiting room |
| `queue:admitted:{showtimeId}:{token}` | string, EX 600 | admitted token |
| `idem:booking:{userId}:{key}` | string bookingId, EX 24h | idempotent create |
Hold/release/confirm are **Lua scripts** (atomic all-or-nothing). DB `sold_seat(showtime_id, seat_code) UNIQUE` is the last line of defense.

## 9. Seed data
- movie-service: 10 movies with **fixed ids 1..10** (Flyway `V2__seed.sql`), mix NOW_SHOWING (1-7) / COMING_SOON (8-10).
  Poster URLs: `https://picsum.photos/seed/movie<id>/400/600`.
- cinema-service: 2 cinemas (Hà Nội, TP.HCM), 2 halls each (8 rows A-H x 10 cols; rows A-C STANDARD, D-G VIP, H COUPLE with 5 seats).
  A `ShowtimeSeeder` (ApplicationRunner) creates showtimes for movies 1-7 for today + next 6 days if no future showtimes exist
  (movie titles/posters denormalized from a static map matching movie seed). One showtime per day is marked `hot=true`.

## 10. Custom metrics (Micrometer)
`booking_created_total`, `booking_confirmed_total`, `booking_expired_total`, `booking_cancelled_total`,
`booking_seat_conflict_total`, `booking_seats_held` (gauge), `payment_succeeded_total`, `payment_failed_total`,
`notification_sent_total{type}`, `outbox_pending` (gauge, common-lib).
