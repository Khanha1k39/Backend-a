# Lộ trình 90 ngày làm chủ Backend Spring Boot (2 năm KN) + DevOps

> **Dự án thực hành:** `D:\cinema-booking` (6 Microservices Spring Boot 3.4 / Java 21 + Frontend React + Full DevOps & Observability).
> **Nhịp học đề xuất:** Ngày thường ~2 tiếng, cuối tuần 3–5 tiếng. Mỗi tuần có 1 ngày **Ôn tập + Mock Interview** để không bị "học trước quên sau".
> **Quy ước:** Học xong ngày nào tick `[x]` ngày đó.

---

## GIAI ĐOẠN 1 (Ngày 1 – 30): Nền tảng Backend vững — Java 21, Spring Core, SQL/JPA, Cache, Search & Sync Communication

### Tuần 1 (Ngày 1 – 7): Môi trường, Kiến trúc tổng thể, Maven, Java 21 & `common-lib`
- [x] **Ngày 1:** Cài JDK 21 + IntelliJ, chạy thử luồng đặt vé WebSocket 2 tab + Mailpit QR, đọc `docs/SPEC.md` & `ADR-0001`, học `pom.xml`, `<optional>true</optional>`, `record`, Virtual Threads (+ Pinning & HikariCP), Spring Boot 3 Auto-Configuration, `ProblemDetail` + `MDC`.
- [ ] **Ngày 2:** Flyway Migration (`V1__init.sql`, `V2__seed.sql`, `ddl-auto: validate`), JPA `LAZY`/`EAGER`, lỗi N+1, `open-in-view: false`, `@Transactional` (Proxy, self-invocation, propagation, rollback), chạy `EXPLAIN ANALYZE` trên `cinema_db`.
- [ ] **Ngày 3:** Hoàn thiện Lab Unit Test `CorrelationIdFilterTest` + tự viết `GlobalExceptionHandlerTest` trong `common-lib`; học JUnit 5 lifecycle (`@BeforeEach`, `@ParameterizedTest`, AssertJ).
- [ ] **Ngày 4:** Java Core phỏng vấn phần 1: `equals`/`hashCode`, `HashMap` / `ConcurrentHashMap` hoạt động bên trong thế nào, `String` pool, `Optional`, Stream API.
- [ ] **Ngày 5:** Java Core phỏng vấn phần 2: JVM Memory Model (Heap Young/Old, Metaspace, Stack), Garbage Collector (G1GC vs SerialGC trong `docker-compose.yml`), OutOfMemoryError.
- [ ] **Ngày 6:** Java Concurrency nền tảng: `Thread`, `Runnable`/`Callable`, `CompletableFuture`, `ExecutorService`, `synchronized` vs `ReentrantLock`, `volatile`, `Atomic*`, `ThreadLocal`.
- [ ] **Ngày 7:** **Ôn tập Tuần 1 + Mock Interview** (Java 21, Spring Boot Auto-Config, `common-lib`, JVM/Collections).

### Tuần 2 (Ngày 8 – 14): PostgreSQL, SQL Tối ưu & JPA/Hibernate Thực chiến (`movie-service`, `cinema-service`)
- [ ] **Ngày 8:** PostgreSQL Index sâu: B-Tree vs Hash vs GIN, Composite Index (quy tắc Leftmost Prefix), Covering Index, khi nào Index **không được dùng** (hàm trên cột, `LIKE '%abc%'`, bảng quá nhỏ).
- [ ] **Ngày 9:** Thực hành `EXPLAIN ANALYZE` trên `booking_db` và `cinema_db`: đọc hiểu `Seq Scan`, `Index Scan`, `Index Only Scan`, `Bitmap Heap Scan`, `Hash Join` vs `Nested Loop`.
- [ ] **Ngày 10:** Transaction Isolation Levels & Lock trong PostgreSQL: Dirty Read, Non-Repeatable Read, Phantom Read; `READ COMMITTED` vs `REPEATABLE READ` vs `SERIALIZABLE`; `SELECT ... FOR UPDATE` vs `FOR UPDATE SKIP LOCKED`.
- [ ] **Ngày 11:** Đọc toàn bộ `movie-service` (`Movie.java`, `MovieRepository.java`, `MovieController.java`, `MovieService.java`): Bean Validation (`@Valid`), phân trang `PagedModel` (`PageSerializationMode.VIA_DTO`).
- [ ] **Ngày 12:** Đọc toàn bộ `cinema-service` (`Cinema`, `Hall`, `Seat`, `Showtime`, `ShowtimeService`, `ShowtimeSeeder`): thuật toán check trùng giờ chiếu (`overlap`), tính giá ghế `STANDARD`/`VIP`/`COUPLE` với `BigDecimal` (rounding mode, scale).
- [ ] **Ngày 13:** Thực hành tối ưu & debug Hibernate: bật SQL log, phát hiện & sửa 1 kịch bản N+1 bằng `JOIN FETCH` / `@EntityGraph`; viết thêm 1 migration `V3` thử nghiệm rồi hoàn tác.
- [ ] **Ngày 14:** **Ôn tập Tuần 2 + Mock Interview** (PostgreSQL Index, Isolation, N+1, `@Transactional`, Flyway).

### Tuần 3 (Ngày 15 – 21): Redis Caching & Elasticsearch Search (`movie-service`)
- [ ] **Ngày 15:** Redis căn bản: kiểu dữ liệu (`String`, `Hash`, `List`, `Set`, `ZSet`), TTL, Persistence (`RDB` vs `AOF` — xem `docker-compose.yml`), Eviction policy (`noeviction` vs `allkeys-lru`).
- [ ] **Ngày 16:** Các chiến lược Cache: Cache-Aside, Read/Write-Through, Write-Behind; đọc `MovieCacheService.java` & `MovieCacheConfig.java` (Redis JSON serializer, `@CacheEvict`).
- [ ] **Ngày 17:** 3 lỗi kinh điển của Cache & cách `movie-service` xử lý: **Avalanche** (`JitteredTtlFunction.java`), **Penetration** (negative TTL 30s trong `MovieCacheEntry.java`), **Stampede** (`@Cacheable(sync = true)`). Tự xóa & viết lại `JitteredTtlFunction`.
- [ ] **Ngày 18:** Elasticsearch căn bản: Inverted Index (tại sao tìm text nhanh hơn `LIKE`), Index/Document/Mapping/Analyzer; gọi trực tiếp API `:9200/movies/_search` xem kết quả.
- [ ] **Ngày 19:** Đồng bộ PostgreSQL → Elasticsearch: đọc `MovieIndexSyncListener.java` (`ApplicationReadyEvent` + `@TransactionalEventListener(AFTER_COMMIT)`), thử `docker stop cinema-elasticsearch-1` kiểm chứng fallback `ILIKE`; tìm hiểu hướng nâng cấp **Debezium CDC**.
- [ ] **Ngày 20:** Testcontainers đầu tiên: đọc và chạy `MovieServiceIT.java` (PostgreSQL + Redis thật trong container, mocked JWT `jwt()`). Tự thêm 1 test case cho `PUT /api/movies/{id}`.
- [ ] **Ngày 21:** **Ôn tập Tuần 3 + Mock Interview** (Redis Cache 3 lỗi kinh điển, Elasticsearch + Graceful Degradation, Testcontainers).

### Tuần 4 (Ngày 22 – 30): Giao tiếp đồng bộ (OpenFeign, gRPC), Resilience4j & Contract Test
- [ ] **Ngày 22:** OpenFeign & Resilience4j trong `cinema-service`: đọc `MovieServiceClient.java`, `MovieCatalogGateway.java`, `application.yml` (Circuit Breaker `CLOSED/OPEN/HALF_OPEN`, `ignore-exceptions` cho `404`).
- [ ] **Ngày 23:** Thực hành phá hỏng để thấy Circuit Breaker mở: tắt `movie-service`, gọi tạo showtime nhiều lần → quan sát trả `503` fallback và xem metric Circuit Breaker trên Prometheus `:9091`.
- [ ] **Ngày 24:** gRPC & Protobuf căn bản: HTTP/2 multiplexing, binary serialization, so sánh REST vs gRPC (`docs/adr/0007-grpc-for-booking-to-cinema.md`); đọc `grpc-api/src/main/proto/showtime.proto`.
- [ ] **Ngày 25:** gRPC Server & Client thực chiến: đọc `ShowtimeGrpcEndpoint.java` (`cinema-service`) và `ShowtimeGrpcClient.java` (`booking-service` — deadline 2s, Retry + Circuit Breaker + Caffeine 30s cache + 1h fallback khi mạch mở).
- [ ] **Ngày 26:** Spring Cloud Contract (Consumer-Driven Contract Testing): đọc `movie-service/src/test/resources/contracts/*.groovy`, `MovieContractBaseTest.java` và `MovieClientContractIT.java` (StubRunner). Thử sửa 1 field ở `MovieDto` xem test bắt lỗi.
- [ ] **Ngày 27:** Chạy & đọc `CinemaServiceIT.java` + `ShowtimeGrpcEndpointTest.java` (in-process gRPC server + gRPC Health check).
- [ ] **Ngày 28:** **Ôn tập tổng hợp Tháng 1** — vẽ lại toàn bộ sơ đồ `movie-service` ↔ `cinema-service` ↔ `booking-service` (gRPC/Feign/Redis/ES/Postgres) từ trí nhớ.
- [ ] **Ngày 29:** **Thực hành tự code nhỏ (Tháng 1):** Tự thêm 1 endpoint mới (VD `GET /api/movies/top-rated`) có Redis cache + unit test + chạy `mvn verify`.
- [ ] **Ngày 30:** **Mock Interview tổng kết Tháng 1** (10 câu hỏi tổng hợp Java 21 + Spring Core + SQL/JPA + Cache/ES + gRPC/Resilience4j).

---

## GIAI ĐOẠN 2 (Ngày 31 – 60): Trái tim Backend 2 năm — Concurrency, Kafka/Outbox, Saga, Realtime & Security

### Tuần 5 (Ngày 31 – 37): Concurrency & Chống bán trùng ghế (`booking-service`) ⭐ TRỌNG TÂM
- [ ] **Ngày 31:** Hiểu bài toán Race Condition khi đặt ghế: tại sao `if (seatAvailable) { save(); }` bị bán trùng (Check-Then-Act)? So sánh Optimistic Lock vs Pessimistic Lock vs Redis Distributed Lock.
- [ ] **Ngày 32:** Đọc kỹ 3 **Redis Lua Scripts**: `hold_seats.lua`, `release_seats.lua`, `confirm_seats.lua` (`booking-service/src/main/resources/redis/`). Hiểu tính **atomic** của Lua trên Redis single-thread và tại sao `release` phải kiểm tra đúng chủ sở hữu `bookingId`.
- [ ] **Ngày 33:** Đọc `SeatHoldStore.java` & `docs/adr/0004-redis-lua-seat-hold-and-db-unique.md`: hiểu cách tái tạo tập `seat:sold:{showtimeId}` từ DB khi Redis miss/restart.
- [ ] **Ngày 34:** Đọc `Booking.java` (`@Version` Optimistic Locking), `SoldSeat.java` (`UNIQUE(showtime_id, seat_code)`), `BookingService.java` & `IdempotencyStore.java` (Redis `Idempotency-Key` TTL 24h).
- [ ] **Ngày 35:** Đọc và chạy `BookingServiceIT.java` — tập trung bài **50 threads cùng tranh 1 ghế**. Thực hành "phá thử": tạo nhánh git tạm, bỏ Redis Lua để tận mắt thấy double booking xảy ra, rồi khôi phục lại!
- [ ] **Ngày 36:** Tìm hiểu **Redisson** (so sánh với Redis Lua tự viết: Watchdog auto-renew, RedLock tranh cãi gì?) để sẵn sàng trả lời khi interviewer hỏi về Redisson.
- [ ] **Ngày 37:** **Ôn tập Tuần 5 + Mock Interview chuyên sâu Concurrency** (vẽ 3 lớp bảo vệ chống oversell, trả lời mọi kịch bản lỗi Redis/DB).

### Tuần 6 (Ngày 38 – 44): Apache Kafka, Transactional Outbox & Idempotent Consumer
- [ ] **Ngày 38:** Apache Kafka kiến trúc cốt lõi: Broker, Topic, Partition, Consumer Group, Offset, Replication Factor, ISR, KRaft (không cần ZooKeeper); đọc `docs/adr/0002-kafka-over-rabbitmq.md`.
- [ ] **Ngày 39:** Producer & Consumer reliability: `acks=all`, `enable.idempotence=true`, `auto-offset-reset`, Ordering theo Partition Key (`aggregateId = bookingId`), Rebalancing.
- [ ] **Ngày 40:** Transactional Outbox đọc từng dòng: `OutboxWriter.java`, `OutboxRelay.java` (`SELECT ... FOR UPDATE SKIP LOCKED`), `OutboxAutoConfiguration.java`; đọc `docs/adr/0003-saga-choreography-and-transactional-outbox.md`.
- [ ] **Ngày 41:** Idempotent Consumer (Inbox Pattern) & Dead Letter Topic: đọc `InboxAutoConfiguration.java` (`ON CONFLICT DO NOTHING`) và `KafkaCommonAutoConfiguration.java` (`DefaultErrorHandler`, `ExponentialBackOffWithMaxRetries`, `DeadLetterPublishingRecoverer` → `.DLT`).
- [ ] **Ngày 42:** Lab thực chiến Kafka + Outbox: bật Kafka UI (`docker compose --profile tools up -d` → `:8090`), tạm tắt `cinema-kafka-1` 30s → tạo booking → xem dòng `published_at IS NULL` trong `outbox_event` → bật lại Kafka thấy event tự đẩy bù không mất!
- [ ] **Ngày 43:** Chống mất/trùng message ở cấp hệ thống: phân biệt At-most-once, At-least-once, Exactly-once; tại sao thực tế hầu hết hệ thống chọn **At-least-once + Idempotent Consumer**.
- [ ] **Ngày 44:** **Ôn tập Tuần 6 + Mock Interview** (Kafka internals, Dual-Write, Outbox `SKIP LOCKED`, Inbox, DLT).

### Tuần 7 (Ngày 45 – 51): Saga Choreography, Payment Idempotency, HMAC Webhook, ShedLock & Notification
- [ ] **Ngày 45:** Saga Pattern (Choreography vs Orchestration vs 2PC): vẽ toàn bộ state machine của `Booking` (`PENDING → CONFIRMED / CANCELLED / EXPIRED / CHECKED_IN`) và đọc `BookingSagaTxService.java`.
- [ ] **Ngày 46:** **ShedLock** & Job hết hạn vé: đọc `BookingExpiryJob.java`, `BookingExpiryService.java`, `ShedLockConfig.java` — hiểu tại sao 3 replica chạy `@Scheduled` cần bảng `shedlock`, và `@Version` ngăn job hết hạn đánh nhau với luồng thanh toán thế nào.
- [ ] **Ngày 47:** `payment-service` phần 1: đọc `PaymentService.java`, `IdempotencyService.java`, `JdbcIdempotencyStore.java` (`REQUIRES_NEW` đặt chỗ slot, SHA-256 fingerprint → `422` khi đổi body, `409` khi request đang chạy song song).
- [ ] **Ngày 48:** `payment-service` phần 2: Strategy Pattern (`PaymentProvider`, `MockPaymentProvider`), ký & xác thực Webhook bằng **HMAC-SHA256** (`HmacSigner.java` — so sánh constant-time `MessageDigest.isEqual` chống timing attack), webhook dedup (`webhook_event`), luồng hoàn tiền bù trừ (`RefundRequested` → `PaymentRefunded`).
- [ ] **Ngày 49:** `notification-service` (MongoDB + Kafka `@RetryableTopic` + Mail/QR): đọc `NotificationEventConsumer.java`, `MongoInboxGuard.java`, `QrCodeGenerator.java`, `EmailTemplateRenderer.java`; chạy `PaymentServiceIT` & `NotificationServiceIT`.
- [ ] **Ngày 50:** **Bài tập thực hành:** Tự viết thêm 1 mock provider mới (`VnPayMockProvider` implements `PaymentProvider`) trong `payment-service` + viết unit test kiểm chứng Strategy Registry chọn đúng provider.
- [ ] **Ngày 51:** **Ôn tập Tuần 7 + Mock Interview** (Saga compensation khi thanh toán trễ, Idempotency-Key 3 trạng thái, HMAC webhook, ShedLock).

### Tuần 8 (Ngày 52 – 60): WebSocket Realtime, Virtual Queue, Keycloak OAuth2 & API Gateway
- [ ] **Ngày 52:** WebSocket STOMP + Redis Pub/Sub đa replica: đọc `WebSocketConfig.java`, `RedisPubSubConfig.java`, `SeatUpdatePublisher.java` (`AFTER_COMMIT`), `SeatUpdateSubscriber.java`. Hiểu tại sao 3 replica không có Redis Pub/Sub sẽ bị mất thông báo realtime.
- [ ] **Ngày 53:** Virtual Queue (Phòng chờ ảo cho suất hot): đọc `VirtualQueueStore.java` (Redis `ZSET` rank/score + `queue:admitted:*`), `QueueAdmitterJob.java` (ShedLock), `VirtualQueueController.java`; test trên Frontend với suất chiếu `🔥 Hot`.
- [ ] **Ngày 54:** OAuth2 / OpenID Connect & Keycloak: hiểu Authorization Code Flow + **PKCE (S256)**, Access Token vs Refresh Token vs ID Token, JWKS public/private key (`RS256`); đọc `infra/keycloak/realm-cinema.json` & `docs/adr/0005-keycloak-oauth2-oidc.md`.
- [ ] **Ngày 55:** Spring Security Resource Server & RBAC: đọc `ResourceServerAutoConfiguration.java`, `KeycloakJwtAuthenticationConverter.java`, `CurrentUser.java`, `@PreAuthorize("hasRole('ADMIN')")`. Decode JWT từ `./scripts/get-token.ps1` trên jwt.io.
- [ ] **Ngày 56:** `api-gateway` (Spring Cloud Gateway Reactive): đọc `api-gateway/src/main/resources/application.yml`, `SecurityConfig.java`, `RateLimiterConfig.java` (Redis Token Bucket: 20/40 mặc định, 5/10 cho `POST /api/bookings/**`), `CorrelationAndUserHeaderFilter.java` (chống spoof `X-User-Id`), `FallbackController.java`.
- [ ] **Ngày 57:** Đọc & chạy `ApiGatewayRoutingIT.java` (WireMock test routing, 401, CORS preflight, Circuit Breaker 503, Rate Limit 429); đọc `docs/adr/0006-no-service-registry-dns-and-k8s-services.md`.
- [ ] **Ngày 58:** Đọc nhanh cấu trúc Frontend (`frontend/src/auth/keycloak.ts`, `api/client.ts`, `hooks/useSeatUpdates.ts`, `pages/SeatSelectionPage.tsx`, `CheckoutPage.tsx`) để hiểu cách client giao tiếp chuẩn với Backend (PKCE refresh token, STOMP, Idempotency-Key).
- [ ] **Ngày 59:** **Ôn tập tổng hợp Tháng 2** — tự vẽ full sequence diagram từ lúc User mở web chọn suất hot → xếp hàng → giữ ghế → thanh toán trễ → hoàn tiền → nhận mail.
- [ ] **Ngày 60:** **Mock Interview tổng kết Tháng 2** (10 câu hỏi chuyên sâu Concurrency + Kafka/Outbox + Saga + Security/Gateway).

---

## GIAI ĐOẠN 3 (Ngày 61 – 90): DevOps Thực chiến, Observability, Load Testing, Mini Capstone & Chốt Phỏng Vấn

### Tuần 9 (Ngày 61 – 67): Docker, Docker Compose & Linux/Networking căn bản
- [ ] **Ngày 61:** Docker internals cơ bản: Image vs Container, UnionFS Layers, Volume vs Bind Mount, Bridge Network & DNS nội bộ container.
- [ ] **Ngày 62:** Mổ xẻ `Dockerfile` (multi-stage build, BuildKit `--mount=type=cache,sharing=locked`, Spring Boot layered JAR, non-root `USER app`, `JAVA_TOOL_OPTIONS`) và `frontend/Dockerfile` + `nginx.conf` (SPA fallback, gzip, `docker-entrypoint.sh`).
- [ ] **Ngày 63:** Mổ xẻ `docker-compose.yml`: `healthcheck`, `depends_on: service_healthy`, `YAML anchors (&spring-common)`, `deploy.resources.limits`, log rotation.
- [ ] **Ngày 64:** Linux & Networking cho Backend: lệnh hay dùng (`ps`, `top`/`htop`, `ss`/`netstat`, `curl`, `grep`, `tail -f`, `df -h`, `free -m`), HTTP/1.1 vs HTTP/2, TCP 3-way handshake, DNS, TLS/HTTPS, Reverse Proxy (Nginx).
- [ ] **Ngày 65:** Thực hành Debug container thực chiến: `docker stats`, `docker history`, `docker inspect`, `docker exec`, mô phỏng OOMKilled (exit code `137`) rồi sửa lại; hiểu JVM memory tuning trong container.
- [ ] **Ngày 66:** Bảo mật container & quản lý Secret: tại sao không commit `.env`/secret vào Git, non-root + `readOnlyRootFilesystem`, quét lỗ hổng bằng **Trivy** (`docker run aquasec/trivy ...`).
- [ ] **Ngày 67:** **Ôn tập Tuần 9 + Mock Interview** (Docker multi-stage, OOM 137, Networking/HTTP/HTTPS, Nginx).

### Tuần 10 (Ngày 68 – 74): Observability (LGTM + OpenTelemetry) & Load Testing (k6)
- [ ] **Ngày 68:** 3 trụ cột Observability & 4 Golden Signals (Latency, Traffic, Errors, Saturation); đọc `docs/adr/0008-observability-lgtm-otel.md` và `docker-compose.observability.yml`.
- [ ] **Ngày 69:** Prometheus & Micrometer: đọc `prometheus.yml`, `alerts.yml` (6 alert rules), `BookingMetrics.java`; phân biệt Counter / Gauge / Timer(Histogram); thực hành gõ 5 câu **PromQL** cơ bản trên `:9091` (`rate()`, `histogram_quantile(0.95, ...)`).
- [ ] **Ngày 70:** Logging tập trung (ECS JSON + Promtail + Loki) & Distributed Tracing (OpenTelemetry + Tempo): đọc `promtail-config.yml`, `datasources.yml`; thực hành lần từ 1 request trên Tempo nhảy sang đúng dòng log Loki qua `traceId`.
- [ ] **Ngày 71:** Grafana Dashboards: khám phá 2 dashboard `Cinema Overview` và `Booking Business` (`http://localhost:3001`), hiểu từng biểu đồ JVM Heap, HikariCP Active/Pending, Outbox Pending, Seat Conflicts.
- [ ] **Ngày 72:** Load Testing với k6 phần 1: đọc `load-test/seat-race.js`, `browse.js`, `booking-flow.js`; tự tay chạy `browse.js` (10 → 120 RPS) trong lúc mở Grafana theo dõi p95 latency & Redis cache hit.
- [ ] **Ngày 73:** Load Testing với k6 phần 2: chạy `seat-race.js` (1000 VUs) và `booking-flow.js`, lưu kết quả thật vào `load-test/README.md`, chụp ảnh màn hình Grafana & k6 summary để đưa vào README/CV!
- [ ] **Ngày 74:** **Ôn tập Tuần 10 + Mock Interview** (xử lý tình huống: *"Production báo lỗi 500 tăng vọt lúc 20h, quy trình 5 phút đầu tiên bạn debug thế nào?"*).

### Tuần 11 (Ngày 75 – 81): Kubernetes + Helm, GitHub Actions CI/CD & Terraform AWS
- [ ] **Ngày 75:** Kubernetes cốt lõi: Cluster/Node/Pod, Deployment/ReplicaSet, Service (`ClusterIP`/`NodePort`/`LoadBalancer`), Ingress, ConfigMap & Secret.
- [ ] **Ngày 76:** Vận hành K8s chuẩn Production: Liveness vs Readiness vs Startup Probe (khác nhau gì nếu sai?), Resource `requests` vs `limits`, Rolling Update (`maxUnavailable: 0`), **HPA** (auto-scale CPU 70%), **PDB**.
- [ ] **Ngày 77:** Helm Charts trong dự án: đọc `infra/helm/cinema/values.yaml`, `values-local.yaml`, `templates/{deployment,hpa,pdb,ingress}.yaml` và `infra/k8s/cert-manager/`.
- [ ] **Ngày 78:** Thực hành Kubernetes thật trên **Minikube**: cài Helm (`winget install Helm.Helm`), khởi chạy `minikube`, deploy thử theo `docs/devops.md` / `scripts/k8s-deploy.ps1`, luyện 10 lệnh `kubectl` thông dụng (`get`, `describe`, `logs`, `exec`, `port-forward`, `rollout`).
- [ ] **Ngày 79:** CI/CD với GitHub Actions: đọc kỹ `.github/workflows/ci.yml`, `cd.yml`, `dependabot.yml`; đẩy dự án lên GitHub cá nhân của bạn để xem pipeline CI chạy thực tế (Maven verify + Testcontainers + Frontend build + Trivy + Helm lint).
- [ ] **Ngày 80:** Terraform AWS (đọc hiểu IaC): đọc `infra/terraform/aws/{vpc,eks,rds,redis,ecr,msk,backend}.tf` — hiểu Terraform `init/plan/apply`, Remote State (S3 + DynamoDB lock) và kiến trúc deploy thật lên AWS.
- [ ] **Ngày 81:** **Ôn tập Tuần 11 + Mock Interview** (K8s Probes/HPA/Ingress, CI/CD pipeline, Terraform IaC).

### Tuần 12 (Ngày 82 – 90): Mini Capstone (Tự code 100%) + Hoàn thiện CV & Tổng duyệt Phỏng Vấn
- [ ] **Ngày 82:** **Mini Capstone (Thiết kế):** Chọn 1 tính năng mới tự code 100% — gợi ý **Voucher/Mã giảm giá có giới hạn lượt dùng** (hoặc **API Admin Refund thủ công**). Viết thiết kế ngắn (DB migration, API, xử lý concurrency).
- [ ] **Ngày 83:** **Mini Capstone (Backend):** Viết Flyway migration mới, Entity/Repository/Service, xử lý chống dùng quá lượt (Redis Lua hoặc Optimistic Lock `@Version`).
- [ ] **Ngày 84:** **Mini Capstone (Test):** Viết Unit Test + Testcontainers Integration Test (kể cả test đa luồng tranh voucher) và chạy `mvn verify` xanh 100%.
- [ ] **Ngày 85:** **Mini Capstone (Tích hợp & Push GitHub):** Chạy thử end-to-end qua Docker Compose, push PR lên GitHub để GitHub Actions CI pass xanh → merge vào `main`.
- [ ] **Ngày 86:** **Luyện System Design ngắn (mức 2 năm):** Tập vẽ trên giấy trắng (trong 15 phút) thiết kế 3 bài toán hay hỏi: (1) Đặt vé xem phim / Flash sale, (2) Rút gọn link (URL Shortener), (3) Rate Limiter.
- [ ] **Ngày 87:** **Luyện Coding/DSA nhẹ (đủ vượt vòng sàng lọc):** 10 bài LeetCode Easy/Medium trọng tâm (Two Pointers, HashMap, Sliding Window, Binary Search, BFS/DFS cơ bản) + 5 bài SQL (`GROUP BY`, `HAVING`, `Window Function ROW_NUMBER/RANK`, `LEFT JOIN`).
- [ ] **Ngày 88:** **Hoàn thiện CV & GitHub Portfolio:** Chuẩn hoá `README.md` kèm ảnh thật (Frontend, Grafana, k6 `1/999`), viết bullet CV theo công thức **Vấn đề → Giải pháp → Số liệu thật**, cập nhật LinkedIn.
- [ ] **Ngày 89:** **Mock Interview Tổng duyệt #1 (Full 60 phút — Technical sâu):** Hỏi trộn toàn bộ 15 câu trọng tâm từ Java 21, SQL, Redis, Kafka/Outbox, Saga, K8s, Observability.
- [ ] **Ngày 90:** **Mock Interview Tổng duyệt #2 (System Design + Behavioral + Fix điểm yếu cuối)** → **Sẵn sàng rải CV & chinh phục vị trí Backend Spring Boot 2 năm KN!** 🚀

---

## Mẹo duy trì kỷ luật 90 ngày
- **Không cần học hoàn hảo ngay lần đầu** — ngày nào bận chỉ cần dành tối thiểu **30 phút** để giữ chuỗi (streak) không bị đứt.
- **Mỗi cuối tuần (Ngày 7, 14, 21...):** Quay lại chat này nhắn *"Mock Interview Tuần X"* để kiểm tra thật, phát hiện lỗ hổng ngay lập tức.
- **Lên mạng tìm JD (Job Description)** vị trí *Backend Java Spring Boot (1–3 năm)* ở Tuần 4 và Tuần 8 để đối chiếu xem mình đã phủ được bao nhiêu % yêu cầu thị trường!
