# Lộ trình 3 tháng (12 tuần) làm chủ toàn bộ hệ thống Cinema Booking

> **Mục tiêu:** Sau 12 tuần, bạn không chỉ *chạy được* dự án này mà còn **hiểu từng dòng code cốt lõi, tự debug/sửa/viết lại được các cơ chế khó** và **trả lời tự tin mọi câu hỏi phỏng vấn Backend Spring Boot (2 năm kinh nghiệm) + DevOps**.
>
> **Thời lượng đề xuất:** ~2 giờ/ngày (tối ngày thường) + 4–5 giờ cuối tuần (~15–18 giờ/tuần).

---

## Nguyên tắc học để kiến thức là của mình (QUAN TRỌNG)

1. **Đừng chỉ đọc code bằng mắt** — mỗi tuần đều có bài tập **tự phá (break it)**, **đặt breakpoint debug**, hoặc **xóa 1 class rồi tự viết lại không nhìn code cũ**, xong chạy lại test (`mvn verify`) đến khi xanh.
2. **Đọc kèm ADR** trong `docs/adr/` mỗi khi học tới một quyết định kiến trúc — đó chính là kịch bản trả lời câu hỏi *"Tại sao em chọn X thay vì Y?"*.
3. **Ghi chú bằng lời của bạn**: cuối mỗi tuần, thử giải thích to thành tiếng (trong 3 phút) những gì vừa học như đang trả lời phỏng vấn. Chỗ nào ấp úng là chỗ chưa hiểu thật.
4. **Cài JDK 21 + IntelliJ IDEA (Community/Ultimate)** ở Tuần 1 để đọc code, nhảy định nghĩa (`Ctrl+Click`) và debug trực tiếp (còn chạy test có thể dùng IntelliJ hoặc `./scripts/mvn-docker.ps1`).

---

## THÁNG 1 (Tuần 1–4): Nền tảng Backend vững — Spring Core, Database, Cache, Search & Sync Communication

### Tuần 1 — Java 21, Spring Boot Auto-Configuration & Chuẩn hoá API (`common-lib`)
**Mục tiêu:** Hiểu cách Spring Boot khởi chạy, cơ chế DI/IoC, Auto-Configuration và cách thiết kế thư viện dùng chung cho microservices.

- **Đọc code trong repo:**
  - `pom.xml` (parent BOM, `dependencyManagement`, multi-module)
  - `common-lib/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
  - `common-lib/.../web/ApiException.java`, `GlobalExceptionHandler.java`, `CorrelationIdFilter.java`
  - Đọc `docs/SPEC.md` + `docs/adr/0001-microservices-database-per-service.md`
- **Kiến thức nền bổ sung:** Java 21 (`record`, Virtual Threads vs Platform Threads), Spring Bean lifecycle, `@ConditionalOnProperty` / `@ConditionalOnClass`, chuẩn lỗi RFC 7807 `ProblemDetail`, Servlet Filter & `MDC` trong logging.
- **Thực hành:**
  1. Cài Temurin JDK 21 (`winget install EclipseAdoptium.Temurin.21.JDK`) và mở `D:\cinema-booking` bằng IntelliJ IDEA.
  2. Gửi 1 request tới `http://localhost:8080/api/movies/999` kèm header `X-Correlation-Id: test-123` → kiểm tra response `ProblemDetail` và tìm dòng log có `test-123` trong `docker logs cinema-movie-service-1`.
  3. **Bài tập:** Tự thêm một error code mới trong `movie-service`, throw `ApiException` và viết unit test kiểm tra `GlobalExceptionHandler` trả đúng JSON.
- **Đầu ra (tự kiểm tra):** Giải thích được `AutoConfiguration` hoạt động thế nào, `MDC` làm sao gắn `correlationId` vào mọi dòng log, và tại sao Virtual Threads giúp tăng throughput cho I/O-bound service.

---

### Tuần 2 — PostgreSQL, JPA/Hibernate, Flyway & Transaction (`movie-service`, `cinema-service`)
**Mục tiêu:** Làm chủ SQL, Index, Transaction (`@Transactional`) và tránh các bẫy kinh điển của Hibernate (câu hỏi rớt nhiều nhất ở mức 2 năm!).

- **Đọc code trong repo:**
  - `movie-service/src/main/resources/db/migration/V1__init.sql`, `V2__seed.sql`
  - `cinema-service/src/main/resources/db/migration/V1__init.sql`, `V2__seed.sql`
  - `cinema-service/.../application/ShowtimeService.java`, `ShowtimeSeeder.java`
  - `cinema-service/.../infrastructure/persistence/ShowtimeRepository.java`
- **Kiến thức nền bổ sung:**
  - PostgreSQL: B-Tree index, Composite index (quy tắc leftmost prefix), `EXPLAIN ANALYZE`, các mức Isolation (`READ COMMITTED`, `REPEATABLE READ`, `SERIALIZABLE`), Deadlock.
  - Spring `@Transactional`: cơ chế Proxy (tại sao **self-invocation** không mở transaction!), `propagation` (`REQUIRED`, `REQUIRES_NEW`), `rollbackFor`, `open-in-view: false`.
  - Hibernate: Lazy vs Eager, vấn đề **N+1 query** và cách xử lý (`JOIN FETCH`, `@EntityGraph`).
- **Thực hành:**
  1. Kết nối vào Postgres (`localhost:5432`) bằng DBeaver/DataGrip (`cinema/cinema` → `cinema_db`), chạy `EXPLAIN ANALYZE` cho query tìm suất chiếu theo ngày/phim.
  2. Bật `spring.jpa.show-sql=true` trên `cinema-service`, gọi `GET /api/showtimes/1` và đếm xem Hibernate bắn bao nhiêu câu SQL.
  3. **Bài tập:** Viết thêm migration `V3__...sql` (thêm cột mới hoặc index mới) để hiểu Flyway validate với `ddl-auto: validate` hoạt động chặt chẽ ra sao.
- **Đầu ra:** Trả lời rành mạch N+1 là gì, tại sao dự án tắt `open-in-view: false`, và `REQUIRES_NEW` khác `REQUIRED` ở đâu.

---

### Tuần 3 — Redis Caching & Elasticsearch Full-Text Search (`movie-service`)
**Mục tiêu:** Nắm chắc 3 bài toán kinh điển của Cache (Avalanche, Penetration, Stampede) và đồng bộ dữ liệu DB → Elasticsearch an toàn.

- **Đọc code trong repo:**
  - `movie-service/.../application/MovieService.java`, `MovieCacheService.java`
  - `movie-service/.../infrastructure/cache/MovieCacheConfig.java`, `JitteredTtlFunction.java`, `MovieCacheEntry.java`
  - `movie-service/.../infrastructure/search/ElasticsearchMovieSearchAdapter.java`, `MovieIndexSyncListener.java`
  - Test: `movie-service/.../MovieServiceIT.java`
- **Kiến thức nền bổ sung:** Cache-Aside vs Write-Through vs Write-Behind; TTL jitter; Negative caching (hoặc Bloom Filter); Singleflight / `sync = true`; `@TransactionalEventListener(phase = AFTER_COMMIT)` (tại sao không index ES ngay trong transaction DB?).
- **Thực hành:**
  1. Dùng `docker exec -it cinema-redis-1 redis-cli MONITOR`, gọi `GET /api/movies/1` 2 lần liên tiếp và `GET /api/movies/999` 2 lần liên tiếp → quan sát cache hit và negative cache TTL 30s.
  2. Chạy `docker stop cinema-elasticsearch-1`, gọi `GET /api/movies/search?q=Mai` → xem log fallback sang Postgres `ILIKE`, sau đó bật lại ES.
  3. **Bài tập:** Tự xóa `JitteredTtlFunction.java` và tự viết lại từ đầu + chạy pass `JitteredTtlFunctionTest`.
- **Đầu ra:** Giải thích rõ Cache Avalanche / Penetration / Stampede và chỉ đúng đoạn code nào trong `movie-service` xử lý từng lỗi.

---

### Tuần 4 — Giao tiếp đồng bộ (OpenFeign, gRPC), Resilience4j & Contract Testing
**Mục tiêu:** Biết khi nào dùng REST vs gRPC, cách bảo vệ hệ thống bằng Circuit Breaker/Retry/Fallback và kiểm thử hợp đồng giữa 2 service.

- **Đọc code trong repo:**
  - `grpc-api/src/main/proto/showtime.proto` + `docs/adr/0007-grpc-booking-to-cinema.md`
  - `cinema-service/.../infrastructure/grpc/ShowtimeGrpcEndpoint.java`
  - `booking-service/.../infrastructure/grpc/ShowtimeGrpcClient.java`
  - `cinema-service/.../infrastructure/client/MovieServiceClient.java`, `MovieCatalogGateway.java`
  - Contract tests: `movie-service/src/test/resources/contracts/*.groovy` và `cinema-service/.../contract/MovieClientContractIT.java`
- **Kiến thức nền bổ sung:** HTTP/2 + Protobuf binary serialization trong gRPC; Circuit Breaker state machine (`CLOSED` → `OPEN` → `HALF_OPEN`); phân biệt business error (`404` → `ignore-exceptions`) với infrastructure error (`5xx`/timeout → trip breaker).
- **Thực hành:**
  1. Chạy `docker stop cinema-cinema-service-1`, gọi liên tiếp `GET /api/bookings/showtimes/1/seats` → quan sát `booking-service` trả fallback từ Caffeine cache và chuyển trạng thái Circuit Breaker trên `/actuator/prometheus`.
  2. Thử sửa tên 1 field trong `MovieDto` của `movie-service` rồi chạy `mvn verify` trên `movie-service,cinema-service` → xem **Spring Cloud Contract** bắt gãy API như thế nào!
- **Đầu ra:** Giải thích tại sao `booking → cinema` dùng gRPC + Caffeine fallback, còn `booking → payment` lại dùng Kafka; giải thích tại sao `404` không được tính là lỗi mở Circuit Breaker.

---

## THÁNG 2 (Tuần 5–8): Trái tim Backend 2 năm — Concurrency, Kafka/Outbox, Saga & Security

### Tuần 5 — Xử lý đồng thời & Chống bán trùng ghế (`booking-service`) ⭐ TRỌNG TÂM PHỎNG VẤN
**Mục tiêu:** Nắm nằm lòng cơ chế chống oversell nhiều lớp (Defense in Depth) — phần ăn điểm cao nhất trong CV.

- **Đọc code trong repo:**
  - `booking-service/src/main/resources/redis/hold_seats.lua`, `release_seats.lua`, `confirm_seats.lua`
  - `booking-service/.../infrastructure/redis/SeatHoldStore.java`
  - `booking-service/.../domain/Booking.java` (`@Version`), `SoldSeat.java` (`UNIQUE(showtime_id, seat_code)`)
  - `booking-service/.../application/BookingService.java`
  - `docs/adr/0004-redis-lua-seat-hold-and-db-unique.md`
  - Test: `BookingServiceIT.java` (đặc biệt test **50 threads cùng tranh 1 ghế**)
- **Kiến thức nền bổ sung:** Redis single-threaded event loop & tính atomic của Lua script; so sánh Optimistic Lock vs Pessimistic Lock (`SELECT FOR UPDATE`) vs Distributed Lock (Redis `SET NX EX` / Redisson); vấn đề khi Redis mất dữ liệu / restart giữa chừng.
- **Thực hành:**
  1. Đọc từng dòng 3 file `.lua`, tự giải thích tại sao `release_seats.lua` phải kiểm tra `redis.call('GET', key) == bookingId` trước khi `DEL`.
  2. **Bài tập lớn:** Thử tạm bỏ bước gọi Redis Lua trong 1 nhánh git riêng (chỉ check DB rồi insert), chạy lại test 50 luồng trong `BookingServiceIT` → chứng kiến race condition xảy ra ngay trước mắt, rồi khôi phục lại.
  3. Chạy lại k6 `load-test/seat-race.js` và đọc log Redis + Postgres.
- **Đầu ra:** Vẽ lại được từ trí nhớ sơ đồ 3 lớp bảo vệ chống bán trùng ghế (Redis Lua → `@Version` Optimistic Lock → Postgres `UNIQUE(showtime_id, seat_code)`).

---

### Tuần 6 — Apache Kafka, Transactional Outbox & Idempotent Consumer (`common-lib`)
**Mục tiêu:** Giải quyết bài toán Dual-Write (ghi DB thành công nhưng gửi Kafka thất bại hoặc ngược lại) và xử lý message trùng lặp.

- **Đọc code trong repo:**
  - `common-lib/.../event/EventEnvelope.java`, `Events.java`, `Topics.java`
  - `common-lib/.../outbox/OutboxWriter.java`, `OutboxRelay.java`, `OutboxAutoConfiguration.java`
  - `common-lib/.../inbox/InboxAutoConfiguration.java` (`InboxGuard`)
  - `common-lib/.../kafka/KafkaCommonAutoConfiguration.java` (Retry + Exponential Backoff + `.DLT`)
  - `docs/adr/0002-kafka-over-rabbitmq.md` và `docs/adr/0003-saga-choreography-and-outbox.md`
- **Kiến thức nền bổ sung:** Kafka Topic, Partition, Consumer Group, Offset commit, Ordering guarantee (tại sao Kafka key = `bookingId`?); At-least-once vs At-most-once vs Exactly-once; `SELECT ... FOR UPDATE SKIP LOCKED` trong PostgreSQL.
- **Thực hành:**
  1. Mở Kafka UI (`docker compose --profile tools up -d` → `http://localhost:8090`), tạo 1 booking trên web và xem từng message JSON xuất hiện trong `booking.events` và `payment.events`.
  2. Dừng `cinema-kafka-1` 30 giây, tạo booking mới → kiểm tra bảng `outbox_event` trong `booking_db` thấy row có `published_at IS NULL`, bật lại Kafka → thấy `OutboxRelay` tự bắn bù không mất event!
  3. **Bài tập:** Tự gửi 1 event trùng `eventId` vào Kafka và xác nhận `InboxGuard` (`ON CONFLICT DO NOTHING`) bỏ qua không xử lý 2 lần.
- **Đầu ra:** Giải thích mượt bài toán Dual-Write, tại sao cần Outbox + Inbox, và `FOR UPDATE SKIP LOCKED` giúp chạy nhiều instance `OutboxRelay` song song như thế nào.

---

### Tuần 7 — Saga Choreography, Payment Idempotency, HMAC Webhook & ShedLock
**Mục tiêu:** Làm chủ luồng giao dịch phân tán qua 3 service (`booking` ↔ `payment` → `notification`) kể cả mọi edge case (thanh toán thất bại, hết hạn, thanh toán trễ).

- **Đọc code trong repo:**
  - `booking-service/.../application/BookingSagaTxService.java`, `BookingExpiryJob.java`, `BookingExpiryService.java`
  - `payment-service/.../application/PaymentService.java`, `IdempotencyService.java`
  - `payment-service/.../infrastructure/security/HmacSigner.java`
  - `payment-service/.../infrastructure/provider/PaymentProvider.java`, `MockPaymentProvider.java`
  - `notification-service/.../infrastructure/kafka/NotificationEventConsumer.java`, `MongoInboxGuard.java`, `QrCodeGenerator.java`
- **Kiến thức nền bổ sung:** Saga Choreography vs Orchestration; Compensating Transaction; Idempotency-Key (hash body để phát hiện dùng lại key với payload khác → `422`); Constant-time comparison chống Timing Attack trong HMAC; ShedLock chống chạy trùng `@Scheduled` trên nhiều pod; `@RetryableTopic` trong Spring Kafka.
- **Thực hành:**
  1. Test cả 3 luồng trên Frontend (`http://localhost:3000`): (a) Thanh toán thành công → xem email QR ở Mailpit `:8025`, (b) Mô phỏng thất bại → ghế tự nhả, (c) Tạo booking rồi chờ hết hạn (có thể chỉnh tạm `BOOKING_HOLD_TTL_SECONDS=30`) → kiểm tra ShedLock chuyển sang `EXPIRED`.
  2. Dùng Postman/PowerShell gọi `POST /api/payments/webhook` với `X-Signature` sai → nhận `401`; gọi 2 lần cùng `transactionRef` → kiểm tra dedup.
  3. **Bài tập:** Viết thêm 1 `PaymentProvider` giả lập mới (VD `VnPayMockProvider`) dựa theo Strategy Pattern có sẵn.
- **Đầu ra:** Vẽ được state machine của `Booking` và `Payment`, giải thích kịch bản "user trả tiền đúng giây thứ 601 khi vé vừa hết hạn" được bù trừ hoàn tiền ra sao.

---

### Tuần 8 — WebSocket Realtime, Virtual Queue, Keycloak OAuth2 & API Gateway
**Mục tiêu:** Hiểu bảo mật OAuth2/OIDC/JWT, rate limiting phân tán ở Gateway, và thiết kế tính năng realtime đa replica.

- **Đọc code trong repo:**
  - `booking-service/.../config/WebSocketConfig.java`, `RedisPubSubConfig.java`, `SeatUpdatePublisher.java`, `SeatUpdateSubscriber.java`
  - `booking-service/.../infrastructure/redis/VirtualQueueStore.java`, `QueueAdmitterJob.java`
  - `api-gateway/src/main/resources/application.yml`, `SecurityConfig.java`, `RateLimiterConfig.java`, `CorrelationAndUserHeaderFilter.java`
  - `common-lib/.../security/ResourceServerAutoConfiguration.java`, `KeycloakJwtAuthenticationConverter.java`
  - `infra/keycloak/realm-cinema.json` + `docs/adr/0005-keycloak-oauth2-oidc.md`, `0006-no-service-registry.md`
- **Kiến thức nền bổ sung:** OAuth2 Authorization Code Flow + PKCE (tại sao SPA không dùng Client Secret?); cấu trúc JWT (Header/Payload/Signature + JWKS public key); Token Bucket algorithm trong Redis Rate Limiter; tại sao WebSocket cần Redis Pub/Sub khi scale 3 replica `booking-service`.
- **Thực hành:**
  1. Mở **2 cửa sổ trình duyệt** (1 thường, 1 ẩn danh) cùng vào 1 suất chiếu → chọn giữ ghế ở tab 1, xem tab 2 tự đổi màu ghế ngay lập tức; mở DevTools → Network → WS xem frame STOMP.
  2. Thử chọn 1 suất chiếu có badge `🔥 Hot` → quan sát Virtual Queue xếp hàng và gửi header `X-Queue-Token`.
  3. Decode 1 JWT token lấy từ `./scripts/get-token.ps1` trên jwt.io để xem `iss`, `sub`, `exp`, `realm_access.roles`.
- **Đầu ra:** Giải thích được luồng xác thực PKCE của Keycloak, defense-in-depth (verify JWT ở cả Gateway lẫn service), và tại sao `CorrelationAndUserHeaderFilter` phải strip header `X-User-Id` do client gửi lên (chống spoofing).

---

## THÁNG 3 (Tuần 9–12): DevOps Thực chiến, Observability, Load Testing & Luyện Phỏng Vấn

### Tuần 9 — Docker, Docker Compose & Linux/Networking cơ bản
**Mục tiêu:** Hiểu sâu cách đóng gói ứng dụng Java tối ưu trên container và tự xử lý lỗi môi trường.

- **Đọc code trong repo:**
  - `Dockerfile`, `.dockerignore`, `frontend/Dockerfile`, `frontend/nginx.conf`, `frontend/docker-entrypoint.sh`
  - `docker-compose.yml`
- **Kiến thức nền bổ sung:** Docker Image layers & cache mount (`--mount=type=cache`); Spring Boot layered JAR (`jarmode=tools extract --layers`); chạy container bằng non-root user; JVM memory flags trong container (`-XX:MaxRAMPercentage`, `-XX:+ExitOnOutOfMemoryError`); Docker bridge network & DNS nội bộ.
- **Thực hành:**
  1. Chạy `docker history cinema/booking-service:local` để xem kích thước từng layer.
  2. Thực hành các lệnh debug thực chiến: `docker stats`, `docker logs --tail 100 -f`, `docker exec -it ... sh`, `docker inspect`, kiểm tra cổng mạng đang chiếm (`netstat`/`Get-NetTCPConnection`).
  3. **Bài tập:** Chỉnh nhỏ RAM của 1 service xuống quá thấp để chứng kiến OOMKilled (exit code 137) rồi khắc phục lại.
- **Đầu ra:** Giải thích được lợi ích của multi-stage build + Spring Boot layered JAR và tại sao không nên chạy Java container bằng user `root`.

---

### Tuần 10 — Observability (Prometheus, Grafana, Loki, Tempo) & Load Test (k6)
**Mục tiêu:** Biết cách theo dõi, tìm bottleneck và truy vết lỗi xuyên suốt 6 microservices như kỹ sư vận hành hệ thống thật.

- **Đọc code trong repo:**
  - `docker-compose.observability.yml`
  - `infra/observability/prometheus/prometheus.yml`, `alerts.yml`
  - `infra/observability/promtail/promtail-config.yml`, `grafana/provisioning/datasources/datasources.yml`
  - `booking-service/.../config/BookingMetrics.java`
  - `load-test/seat-race.js`, `browse.js`, `booking-flow.js` + `docs/adr/0008-observability-lgtm-otel.md`
- **Kiến thức nền bổ sung:** 3 trụ cột Observability (Metrics, Logs, Traces); 4 Golden Signals (Latency, Traffic, Errors, Saturation); PromQL cơ bản (`rate()`, `histogram_quantile(0.95, ...)`); LogQL cơ bản; W3C Trace Context (`traceparent`).
- **Thực hành:**
  1. Bật stack `./scripts/dev-up.ps1 -Observability`, mở Grafana (`http://localhost:3001`), thực hiện 1 giao dịch đặt vé rồi:
     - Xem **Tempo** tìm trace của request `POST /api/bookings` đi từ `api-gateway` → `booking-service` → gRPC `cinema-service` → Redis → Postgres.
     - Bấm nhảy từ Trace sang **Loki** xem đúng các dòng ECS JSON log gắn `traceId` đó.
  2. Chạy cả 3 bài test k6 (`seat-race.js`, `browse.js`, `booking-flow.js`) trong lúc mở dashboard Grafana **Booking Business** & **Cinema Overview**, chụp lại ảnh dashboard + ghi số liệu vào `load-test/README.md`.
- **Đầu ra:** Demo trực tiếp được cách lần theo 1 lỗi từ `correlationId`/`traceId` trên Grafana trong 60 giây.

---

### Tuần 11 — Kubernetes + Helm, GitHub Actions CI/CD & Terraform AWS
**Mục tiêu:** Hiểu kiến trúc triển khai production trên K8s, đọc hiểu pipeline CI/CD và khái niệm IaC.

- **Đọc code trong repo:**
  - `docs/devops.md`
  - `infra/helm/cinema/values.yaml`, `values-local.yaml`, `templates/{deployment,service,hpa,pdb,ingress}.yaml`
  - `infra/helm/cinema-infra/templates/`
  - `.github/workflows/ci.yml`, `cd.yml`
  - `infra/terraform/aws/{vpc,eks,rds,redis,ecr}.tf`
- **Kiến thức nền bổ sung:** K8s Deployment, ReplicaSet, Pod, Service (ClusterIP), Ingress, ConfigMap vs Secret; Liveness vs Readiness vs Startup Probe; HPA (Horizontal Pod Autoscaler) & PDB (Pod Disruption Budget); Rolling Update (`maxUnavailable: 0`); CI vs CD, Trivy vulnerability scan; Terraform state & IaC.
- **Thực hành:**
  1. Cài Helm (`winget install Helm.Helm`), bật `minikube start --cpus=4 --memory=6144` và chạy thử `./scripts/k8s-deploy.ps1` (hoặc ít nhất deploy `cinema-infra` + 2 service để thực hành `kubectl get pods`, `kubectl describe pod`, `kubectl logs`, `kubectl port-forward`, `kubectl rollout status`).
  2. Push repo lên GitHub cá nhân để xem **GitHub Actions `ci.yml`** tự chạy build + Testcontainers + Trivy + Helm lint xanh toàn bộ!
- **Đầu ra:** Phân biệt rõ Readiness vs Liveness probe (điều gì xảy ra nếu cấu hình sai?), giải thích HPA scale `booking-service` như thế nào và quy trình 1 commit đi từ PR đến production.

---

### Tuần 12 — Mini Capstone (Tự code tính năng mới) + Chốt CV & Mock Interview
**Mục tiêu:** Biến toàn bộ kiến thức 11 tuần thành phản xạ tự nhiên và chuẩn bị hồ sơ ứng tuyển cực sắc.

- **Bài tập tổng hợp (tự làm 100%, không nhờ AI viết hộ code chính):**
  Chọn **1 trong 2 tính năng** và tự thêm vào dự án (gồm Flyway migration, code, unit test + Testcontainers IT, cập nhật README):
  - *Option A:* **Mã giảm giá (Voucher/Coupon)** có giới hạn số lượng lượt dùng (áp dụng Redis Lua hoặc Optimistic Lock chống dùng lố voucher + ghi nhận vào `booking`).
  - *Option B:* **API Hoàn tiền thủ công cho Admin** (`POST /api/bookings/{id}/refund` → bắn `RefundRequested` qua Outbox → `payment-service` refund → `notification-service` gửi mail xác nhận).
- **Luyện trả lời 15 câu hỏi phỏng vấn chắc chắn sẽ gặp:**
  1. Kể về dự án gần nhất của em và kiến trúc tổng thể?
  2. Làm sao chống 2 người đặt trùng 1 ghế? Nếu Redis sập thì sao?
  3. Tại sao dùng Redis Lua thay vì gọi `SETNX` trong vòng lặp Java?
  4. Dual-write là gì? Em dùng Outbox + Inbox giải quyết thế nào?
  5. Nếu `booking-service` chạy 3 pod thì `OutboxRelay` và job hết hạn vé có chạy trùng không?
  6. Thanh toán thành công trễ sau khi vé hết hạn thì xử lý sao?
  7. Idempotency-Key trong Payment hoạt động thế nào nếu user gửi lại cùng key nhưng đổi số tiền/body?
  8. Tại sao chọn Kafka thay vì RabbitMQ? Làm sao đảm bảo thứ tự event của 1 booking?
  9. Nếu `notification-service` lỗi SMTP thì message có bị mất không?
  10. Tại sao `booking → cinema` dùng gRPC, còn `booking → payment` dùng Kafka?
  11. Giải thích Cache Avalanche / Penetration / Stampede và cách xử lý trong `movie-service`.
  12. Giải thích `@Transactional` self-invocation, N+1 query, và cách em tối ưu query PostgreSQL.
  13. Khi scale `booking-service` lên 3 replica, WebSocket cập nhật sơ đồ ghế hoạt động thế nào?
  14. Em giám sát hệ thống và tìm nguyên nhân lỗi 500 trên production bằng cách nào?
  15. Kể về kết quả load test k6 và bottleneck em thấy được.
- **Hoàn thiện CV & GitHub:**
  - Ghim repo `cinema-booking` lên đầu GitHub profile, thêm ảnh chụp thật (Frontend chọn ghế, Grafana dashboard, kết quả k6 `1/999` 0 oversell).
  - Viết bullet CV theo công thức **Hành động + Công nghệ + Số liệu thật**, ví dụ:
    - *"Thiết kế hệ thống đặt vé xem phim microservices (6 Spring Boot services, Java 21, Kafka, Redis, gRPC, PostgreSQL/MongoDB/Elasticsearch); xử lý tranh chấp ghế bằng Redis Lua atomic lock + DB unique constraint, kiểm chứng bằng k6 (1.000 concurrent VUs tranh 1 ghế: đúng 1 `201`, 999 `409`, 0 oversell)."*
    - *"Triển khai Saga Choreography với Transactional Outbox (`FOR UPDATE SKIP LOCKED`), Idempotent Consumer và HMAC-signed Webhook; đạt độ phủ test tự động bằng Testcontainers & Spring Cloud Contract."*
    - *"Xây dựng pipeline CI/CD (GitHub Actions, Trivy, SonarCloud), đóng gói Helm Charts (HPA, PDB, Ingress, cert-manager) và thiết lập Observability (Prometheus, Grafana, Loki, OpenTelemetry/Tempo)."*

---

## Bảng theo dõi tiến độ 12 tuần

| Tuần | Trọng tâm | Trạng thái |
|---|---|---|
| 1 | Java 21, Spring Auto-Config, `common-lib`, ProblemDetail, MDC | [ ] |
| 2 | PostgreSQL, Index, `@Transactional`, N+1, Flyway (`movie`, `cinema`) | [ ] |
| 3 | Redis Cache (Avalanche/Penetration/Stampede) & Elasticsearch fallback | [ ] |
| 4 | OpenFeign, gRPC + Protobuf, Resilience4j, Spring Cloud Contract | [ ] |
| 5 | **Concurrency**: Redis Lua, `@Version`, `sold_seat` unique, test 50 luồng | [ ] |
| 6 | Kafka, Transactional Outbox (`SKIP LOCKED`), InboxGuard, DLT | [ ] |
| 7 | Saga Choreography, Payment Idempotency, HMAC Webhook, ShedLock, Mail/QR | [ ] |
| 8 | WebSocket STOMP + Redis Pub/Sub, Virtual Queue, Keycloak PKCE, API Gateway | [ ] |
| 9 | Docker multi-stage layered JAR, Docker Compose, JVM tuning & Linux debug | [ ] |
| 10 | Prometheus, Grafana, Loki, Tempo tracing & k6 Load Testing | [ ] |
| 11 | Kubernetes + Helm (HPA/PDB/Ingress), GitHub Actions CI/CD, Terraform AWS | [ ] |
| 12 | Tự code tính năng mới (Mini Capstone), 15 câu phỏng vấn & hoàn thiện CV | [ ] |
