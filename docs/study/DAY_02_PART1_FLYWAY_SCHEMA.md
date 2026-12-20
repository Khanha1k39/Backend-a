# Ngày 2 — Phần 1: Flyway Migration, Zero-Downtime Schema & Giải Phẫu PostgreSQL trong `cinema-booking`

> **Mục tiêu học (~2 giờ tập trung):** Hiểu bản chất quản trị schema bằng Flyway trong môi trường Production (Kubernetes đa Pod), nắm vững kỹ thuật Zero-Downtime Migration (Expand-and-Contract), giải thích được từng dòng thiết kế SQL trong 4 service của `cinema-booking` (`movie`, `cinema`, `booking`, `payment`), và trả lời tự tin 10 câu hỏi phỏng vấn Backend 2 năm kinh nghiệm.

---

## Chương 1: Tổng quan & Tại sao Production CẤM `ddl-auto: update`

### 1.1. Câu chuyện thực tế: Khi để Hibernate tự sửa Database

Hãy hình dung Database như **nền móng của một tòa chung cư đang có 10.000 người ở**. `spring.jpa.hibernate.ddl-auto: update` giống như việc bạn cho một thợ xây tự ý đập tường, khoan cột mỗi khi bản vẽ Java Entity thay đổi mà **không có bản thiết kế thi công (DDL script)**, **không qua duyệt (Code Review)** và **không có nhật ký sửa chữa (Version Control)**.

Trong Spring Boot + Hibernate, có **5 chế độ `ddl-auto`** bạn bắt buộc phải thuộc lòng để phân biệt khi phỏng vấn:

| Chế độ `ddl-auto` | Hành vi của Hibernate khi khởi động | Dùng ở môi trường nào? | Rủi ro nếu dùng sai |
| :--- | :--- | :--- | :--- |
| **`none`** | Không làm gì cả. | Production (khi tự kiểm soát schema hoàn toàn bằng tool ngoài). | Không phát hiện sớm nếu Entity Java lệch kiểu/tên cột với DB → chỉ phát hiện khi user gặp lỗi SQL 500 lúc runtime. |
| **`validate`** | **Chỉ kiểm tra** xem Entity Java có khớp với bảng/cột hiện tại trong DB không. Nếu lệch → **ném `SchemaManagementException` và dừng khởi động ngay (Fail-Fast)**. | **Production & Staging (Chuẩn mực kết hợp với Flyway/Liquibase)**. | Không có rủi ro phá dữ liệu; chỉ đòi hỏi DB phải được migrate trước khi Hibernate boot. |
| **`update`** | Tự động so sánh Entity với DB rồi sinh `CREATE TABLE` / `ALTER TABLE` để cập nhật thiếu sót. | Chỉ dùng cho prototype nhanh / POC cá nhân. **CẤM trên Production**. | Không drop cột/constraint thừa, không đổi tên cột (tạo cột mới bỏ cột cũ), sinh tên index/FK ngẫu nhiên (`FK3a9f8...`), có thể **lock bảng** gây downtime, không chạy được data migration. |
| **`create`** | **XÓA SẠCH toàn bộ bảng cũ** rồi tạo lại từ đầu mỗi lần khởi động. | Test cục bộ tạm thời. | **Mất trắng 100% dữ liệu Production** ngay lần restart đầu tiên. |
| **`create-drop`** | Tạo toàn bộ schema khi khởi động và **XÓA SẠCH** khi `SessionFactory` tắt. | Unit/Integration test dùng H2 hoặc Testcontainers. | Mất toàn bộ dữ liệu ngay khi tắt ứng dụng. |

### 1.2. Tại sao `ddl-auto: update` là "quả bom nổ chậm" trên Production?

1. **Đổi tên trường thành "tạo cột mới + bỏ hoang cột cũ":** Nếu bạn đổi field `movieTitle` thành `filmTitle`, Hibernate không biết bạn đổi tên — nó chạy `ALTER TABLE ADD COLUMN film_title`, khiến toàn bộ dữ liệu cũ nằm chết ở `movie_title` còn cột mới toàn `NULL`.
2. **Không bao giờ dọn rác & không quản lý được Index nâng cao:** Hibernate không tự xóa cột/bảng đã bỏ, không tạo được **Partial Index** (`WHERE published_at IS NULL`), không dùng được `CREATE INDEX CONCURRENTLY`, không kiểm soát tên constraint (gây khó khi sau này cần `DROP CONSTRAINT`).
3. **Không hỗ trợ Data Migration:** Khi cần vừa thêm cột vừa backfill dữ liệu cũ hay chạy `SELECT setval(...)` sau khi seed, `ddl-auto: update` hoàn toàn bó tay.
4. **Rủi ro Lock bảng không kiểm soát:** Khi 3 Pod khởi động cùng lúc với `update`, chúng cùng bắn DDL vào PostgreSQL → tranh chấp `ACCESS EXCLUSIVE` lock, gây deadlock hoặc treo toàn bộ traffic đang chạy.

### 1.3. Chuẩn Production trong `cinema-booking`: Flyway trước → Hibernate `validate` sau

Kiểm tra cấu hình thực tế trong `application.yml` của cả 4 service (`movie-service`, `cinema-service`, `booking-service`, `payment-service`):

```yaml
# Trích từ movie-service / cinema-service / booking-service application.yml
spring:
  jpa:
    hibernate:
      ddl-auto: validate      # Chỉ đối chiếu, tuyệt đối không tự sửa DB
    open-in-view: false       # Tắt OSIV để tránh giữ DB connection suốt HTTP request
    properties:
      hibernate:
        jdbc:
          time_zone: UTC      # Ép JDBC gửi/nhận timestamp chuẩn UTC
  flyway:
    enabled: true
    locations: classpath:db/migration
```

> **Ghi chú phát hiện từ codebase thật:** Trong `payment-service/src/main/resources/application.yml`, `ddl-auto: validate` và `flyway.enabled: true` đã được bật đúng chuẩn, nhưng hiện chưa khai báo tường minh `hibernate.jdbc.time_zone: UTC` như 3 service còn lại. Khi review code thực tế, ta nên đồng bộ cấu hình này ở cả 4 service để tránh lệch múi giờ JVM khi chạy trên server khác timezone.

Spring Boot Auto-Configuration (`FlywayAutoConfiguration` + `HibernateJpaAutoConfiguration`) tự động đảm bảo thứ tự khởi động bean như sau (`EntityManagerFactory` phụ thuộc vào `FlywayMigrationInitializer`):

```mermaid
flowchart LR
    A[Spring Boot Start] --> B[Khởi tạo HikariCP DataSource]
    B --> C[FlywayMigrationInitializer]
    C --> D{Chạy V1, V2... chưa áp dụng}
    D -- Lỗi SQL / Checksum --> X[Crash App - Fail Fast]
    D -- Thành công --> E[Hibernate EntityManagerFactory]
    E --> F[ddl-auto: validate]
    F -- Entity khớp Schema --> G[App Ready nhận Traffic]
    F -- Lệch cột / sai kiểu --> X
```

Cặp đôi **Flyway + `ddl-auto: validate`** tạo thành **hàng rào kép (Double Safety Net)**:
- **Flyway** là nguồn chân lý duy nhất (Single Source of Truth) về mọi thay đổi schema, có lịch sử Git và được review như code Java.
- **Hibernate `validate`** đóng vai trò "kiểm toán viên" lúc khởi động: nếu dev quên viết migration cho một field mới trong `@Entity`, app chết ngay trên CI/Staging chứ không đợi lên Production mới nổ lỗi 500.

---

## Chương 2: Flyway Internals từ A → Z

### 2.1. Quy ước đặt tên (Naming Convention)

Mọi file SQL trong `classpath:db/migration` bắt buộc tuân theo cấu trúc `<Prefix><Version>__<Description>.sql` (lưu ý **HAI dấu gạch dưới `__`** làm dấu phân cách — thiếu 1 dấu gạch dưới là Flyway bỏ qua hoặc báo lỗi parse ngay!):

| Prefix | Tên loại | Ví dụ | Bản chất & Cách Flyway thực thi |
| :--- | :--- | :--- | :--- |
| **`V`** | **Versioned** | `V1__init.sql`, `V2__seed.sql`, `V202612201500__add_coupon.sql` | Chạy **đúng 1 lần duy nhất** theo thứ tự tăng dần phiên bản. Nội dung **bất biến (immutable)** sau khi đã chạy. |
| **`R`** | **Repeatable** | `R__refresh_revenue_view.sql` | Không có số version. Chạy lại **mỗi khi checksum thay đổi**, luôn chạy **sau** tất cả các file `V`. Rất hợp cho `CREATE OR REPLACE VIEW`, `FUNCTION`, `TRIGGER`. |
| **`U`** | **Undo** *(Teams/Enterprise)* | `U2__seed.sql` | Khai báo lệnh đảo ngược cho `V2`. **Lưu ý phỏng vấn:** Trên thực tế Production ít dùng Undo tự động vì rollback DDL dễ gây mất dữ liệu (ví dụ `DROP COLUMN` không khôi phục được dữ liệu đã ghi). Chuẩn hiện đại là **Roll-forward** (viết `V3` để sửa lỗi thay vì quay ngược `V2`). |

### 2.2. Bảng `flyway_schema_history` & Cơ chế `checksum`

Ngay lần đầu kết nối vào DB, Flyway tự tạo bảng siêu dữ liệu `flyway_schema_history`. Mỗi file migration đã chạy tương ứng với 1 dòng:

| Cột chính | Ý nghĩa thực tế |
| :--- | :--- |
| `installed_rank` | Thứ tự thực tế migration được chạy (`1, 2, 3...`). |
| `version` | Số version trích từ tên file (`1`, `2`,...). Với Repeatable (`R`) cột này là `NULL`. |
| `description` | Phần mô tả sau `__` (dấu `_` được đổi thành khoảng trắng, ví dụ `init`, `seed`). |
| `type` | Thường là `SQL` (hoặc `JDBC`, `BASELINE`). |
| `script` | Tên file tương đối, ví dụ `V1__init.sql`. |
| `checksum` | **Số nguyên CRC32** tính từ nội dung file SQL (bỏ qua khác biệt line-ending `\r\n` vs `\n`). Nếu có ai sửa dù chỉ 1 dấu cách hay comment trong file đã chạy, checksum đổi → lần boot sau Flyway chặn đứng! |
| `execution_time` | Thời gian chạy (ms) — rất hữu ích để audit migration nào chạy chậm. |
| `success` | `true` nếu thành công, `false` nếu thất bại (bảng bị đánh dấu trạng thái **dirty**). |

### 2.3. Cơ chế Locking khi 3 Pod Kubernetes cùng khởi động song song

Đây là câu hỏi kinh điển cho vị trí Backend + DevOps: *"Trên Kubernetes bạn cấu hình `replicas: 3`. Khi deploy version mới có file `V3__add_index.sql`, cả 3 Pod cùng bật lên một lúc. Có bị chạy trùng `V3` gây lỗi `relation already exists` không?"*

**Câu trả lời:** **KHÔNG!** Flyway sử dụng cơ chế khóa phân tán ở tầng Database. Riêng trên **PostgreSQL**, Flyway dùng **Session-level Advisory Lock** (`pg_try_advisory_lock` dựa trên hash của tên schema + tên bảng history):

```mermaid
sequenceDiagram
    participant P1 as Pod 1 (Spring Boot)
    participant P2 as Pod 2 (Spring Boot)
    participant P3 as Pod 3 (Spring Boot)
    participant PG as PostgreSQL (booking_db)

    P1->>PG: SELECT pg_try_advisory_lock(lock_id)
    P2->>PG: SELECT pg_try_advisory_lock(lock_id)
    P3->>PG: SELECT pg_try_advisory_lock(lock_id)
    PG-->>P1: true (Giữ Lock thành công!)
    PG-->>P2: false (Ngủ & retry vòng lặp)
    PG-->>P3: false (Ngủ & retry vòng lặp)

    P1->>PG: Đọc flyway_schema_history → Thấy thiếu V3
    P1->>PG: BEGIN; Chạy V3__add_index.sql; INSERT history; COMMIT;
    P1->>PG: SELECT pg_advisory_unlock(lock_id)

    P2->>PG: SELECT pg_try_advisory_lock(lock_id) → true
    P2->>PG: Đọc flyway_schema_history → Đã có V3! Không làm gì
    P2->>PG: SELECT pg_advisory_unlock(lock_id)

    P3->>PG: Lấy lock → Thấy đã có V3 → Nhả lock → Boot xong
```

> **Lưu ý kiến trúc K8s nâng cao:** Advisory lock cực kỳ an toàn vì gắn với TCP connection/session của PostgreSQL — nếu Pod 1 bị OOMKilled giữa chừng, kết nối đứt và PostgreSQL **tự động giải phóng lock** (không bị lock mồ côi như cờ trong bảng thường). Tuy nhiên ở hệ thống lớn, nhiều team vẫn chạy Flyway trong **Kubernetes InitContainer** hoặc **Pre-upgrade Hook Job** (Helm) để tách biệt vòng đời migration khỏi app container và tránh app pod bị LivenessProbe giết khi migration chạy lâu.

### 2.4. `baseline-on-migrate`: Tích hợp Flyway vào DB đã có sẵn bảng

Nếu bạn vào một dự án legacy đã có sẵn 50 bảng trên Production nhưng chưa từng dùng Flyway:
- Nếu bật Flyway bình thường → lỗi ngay: *"Found non-empty schema without schema history table!"*.
- Giải pháp: Bật `spring.flyway.baseline-on-migrate: true` và `baseline-version: 1`.
- Flyway sẽ tạo bảng `flyway_schema_history`, ghi 1 dòng đặc biệt (`type = 'BASELINE'`, `version = '1'`), **bỏ qua** không chạy lại `V1__init.sql` (file chụp hiện trạng schema cũ), và chỉ thực thi từ `V2` trở đi. Trong khi đó ở môi trường Dev/Test mới tinh (DB rỗng), Flyway vẫn chạy đầy đủ từ `V1` → `V2`!

### 2.5. Migration lỗi giữa chừng: Transactional DDL trên PostgreSQL vs MySQL!

Đây là điểm phân biệt ứng viên hiểu sâu Database với người chỉ dùng công cụ:

- **Trên PostgreSQL (dự án `cinema-booking`):** PostgreSQL hỗ trợ **Transactional DDL**. Flyway mặc định bọc toàn bộ file `V3__xxx.sql` trong một Transaction (`BEGIN ... COMMIT`). Nếu file có 5 câu lệnh (`CREATE TABLE A`, `ALTER TABLE B`, `CREATE INDEX ...`) và câu số 4 bị lỗi cú pháp hoặc vi phạm constraint → PostgreSQL **ROLLBACK sạch sẽ cả câu 1, 2, 3**. Database hoàn toàn nguyên vẹn như chưa từng chạy `V3`! Bạn chỉ cần sửa file SQL rồi deploy lại (nếu dòng `success = false` không được ghi hoặc bạn xóa dòng failed đó bằng `flyway repair`).
- **Trên MySQL / Oracle:** DDL gây ra **Implicit Commit** (tự động commit ngầm ngay khi xong mỗi câu `CREATE TABLE` hay `ALTER TABLE`). Nếu câu 1 chạy xong, câu 2 lỗi → bảng 1 **đã được tạo thật trong DB**, còn `flyway_schema_history` ghi nhận `V3` với `success = false`. Lần sau khởi động, Flyway từ chối chạy tiếp vì lịch sử bị **dirty**. Bạn bắt buộc phải: (1) dọn tay phần đã tạo dở trên DB, (2) chạy lệnh `flyway repair` để xóa bản ghi failed, (3) sửa file SQL rồi mới migrate lại.

---

## Chương 3: Zero-Downtime Database Migration (Expand-and-Contract Pattern)

### 3.1. Bài toán thực tế trên Kubernetes Rolling Update

Khi deploy phiên bản mới `v2` trên Kubernetes bằng chiến lược `RollingUpdate`, hệ thống **không tắt hết `v1` rồi mới bật `v2`**. Trong khoảng thời gian chuyển giao (từ vài chục giây đến vài phút, hoặc nhiều giờ với Canary Deployment), **Pod `v1` và Pod `v2` chạy song song trên CÙNG MỘT PostgreSQL Database**:

```text
          ┌──────────────┐
Traffic ─▶│   Ingress    │
          └──┬────────┬──┘
             ▼        ▼
       ┌──────────┐ ┌──────────┐
       │  Pod v1  │ │  Pod v2  │  <-- Cùng đọc/ghi 1 schema duy nhất!
       │ (Code cũ)│ │(Code mới)│
       └────┬─────┘ └────┬─────┘
            └──────┬─────┘
                   ▼
          ┌─────────────────┐
          │   PostgreSQL    │
          └─────────────────┘
```

**Chuyện gì xảy ra nếu bạn migration "ngây thơ" (Breaking Change)?**
1. **Đổi tên cột trực tiếp:** `ALTER TABLE movie RENAME COLUMN director TO director_name;`
   → Ngay giây đầu tiên Flyway chạy xong ở Pod `v2`, toàn bộ Pod `v1` đang phục vụ user vẫn chạy `SELECT director FROM movie` → **bắn lỗi 500 `column "director" does not exist` hàng loạt!**
2. **Thêm cột `NOT NULL` không có `DEFAULT`:** `ALTER TABLE booking ADD COLUMN channel VARCHAR(20) NOT NULL;`
   → Pod `v1` không biết đến cột `channel`, nó chạy `INSERT INTO booking (id, user_id, ...)` → **lỗi `null value in column "channel" violates not-null constraint`!**

### 3.2. Giải pháp chuẩn công nghiệp: Expand-and-Contract (Parallel Change) trong 4 bước

**Nguyên tắc vàng:** Mọi thay đổi schema phải **tương thích ngược (Backward Compatible)** với phiên bản code `v(N-1)` đang chạy song song.

Hãy áp dụng trực tiếp lên ví dụ đổi tên cột `movie.director` → `movie.director_name` trong `movie-service`:

#### Bước 1 — EXPAND (Mở rộng schema, chưa phá cái cũ)
- **Migration `V3__expand_director_name.sql`:** Thêm cột mới cho phép `NULL`.
  ```sql
  ALTER TABLE movie ADD COLUMN director_name VARCHAR(255) NULL;
  ```
- **Trạng thái hệ thống:** Cả Pod `v1` lẫn Pod `v2` đều sống khỏe vì `director` vẫn còn nguyên, còn `director_name` cho phép `NULL`.

#### Bước 2 — DUAL-WRITE & BACKFILL (Ghi song song + Đồng bộ dữ liệu cũ)
- **Deploy Code `v2`:**
  - Khi ghi (`INSERT`/`UPDATE`): Code `v2` ghi dữ liệu vào **cả hai cột** `director` và `director_name` (Dual-write).
  - Khi đọc (`SELECT`): Code `v2` ưu tiên đọc `director_name`, nếu `NULL` thì fallback sang `director` (hoặc vẫn đọc `director` cho đến khi backfill xong).
- **Chạy Backfill theo từng batch nhỏ** (tránh khóa bảng và phình WAL/vacuum trên PostgreSQL):
  ```sql
  -- Chạy qua batch job / script lặp từng 5.000 dòng thay vì 1 lệnh UPDATE 10 triệu dòng
  UPDATE movie
  SET director_name = director
  WHERE id IN (
      SELECT id FROM movie WHERE director_name IS NULL LIMIT 5000
  );
  ```
- *(Mẹo nâng cao)* Nếu không muốn sửa code `v1` nhưng vẫn muốn đồng bộ khi `v1` ghi vào `director`, có thể gắn tạm một PostgreSQL `BEFORE INSERT OR UPDATE` trigger để tự copy `director` → `director_name` trong giai đoạn chuyển giao.

#### Bước 3 — SWITCH READ & VERIFY (Chuyển đọc hẳn sang cột mới)
- Đảm bảo 100% Pod `v1` đã tắt và không còn dòng nào `director_name IS NULL`.
- **Deploy Code `v3`:** Chỉ đọc và ghi vào `director_name`, ngừng đụng tới cột `director`.
- **Migration `V4__validate_director_name_not_null.sql`:** Thêm ràng buộc `NOT NULL` **không khóa toàn bảng lâu** (kỹ thuật PostgreSQL cực xịn dùng `CHECK ... NOT VALID`):
  ```sql
  -- Bước 3a: Thêm constraint ở trạng thái NOT VALID (chỉ giữ lock cực ngắn, áp dụng cho dòng mới)
  ALTER TABLE movie ADD CONSTRAINT chk_director_name_not_null
      CHECK (director_name IS NOT NULL) NOT VALID;

  -- Bước 3b: Quét kiểm tra dữ liệu cũ bằng SHARE UPDATE EXCLUSIVE lock (KHÔNG chặn đọc/ghi!)
  ALTER TABLE movie VALIDATE CONSTRAINT chk_director_name_not_null;

  -- Bước 3c (PostgreSQL 12+): SET NOT NULL tận dụng CHECK đã valid nên không cần full table scan!
  ALTER TABLE movie ALTER COLUMN director_name SET NOT NULL;
  ALTER TABLE movie DROP CONSTRAINT chk_director_name_not_null;
  ```

#### Bước 4 — CONTRACT (Thu gọn — Xóa cột cũ)
- Sau khi `v3` chạy ổn định trên Production (hết cửa sổ cần rollback nhanh về `v2`):
- **Migration `V5__drop_legacy_director.sql`:**
  ```sql
  ALTER TABLE movie DROP COLUMN director;
  ```

> **Ghi chú nhanh cho bài toán thêm cột `NOT NULL` có giá trị mặc định:** Từ **PostgreSQL 11+**, câu lệnh `ALTER TABLE booking ADD COLUMN channel VARCHAR(20) NOT NULL DEFAULT 'WEB';` là **thao tác metadata tức thì (O(1))**, không viết lại toàn bộ bảng! Pod `v1` khi `INSERT` bỏ qua cột `channel` sẽ tự nhận giá trị `'WEB'`. Chỉ cần chú ý: nó vẫn xin `ACCESS EXCLUSIVE` lock rất ngắn lúc cập nhật catalog, nên vẫn cần đặt `lock_timeout` để tránh xếp hàng sau một query báo cáo chạy chậm.

---

## Chương 4: Mổ xẻ thực chiến toàn bộ Schema của 4 service trong `cinema-booking`

Hệ thống áp dụng triệt để mẫu **Database-per-Service**: 4 PostgreSQL database tách biệt (`movie_db`, `cinema_db`, `booking_db`, `payment_db`) với user/credential riêng. Hệ quả thiết kế quan trọng: **không có Foreign Key xuyên database** — ví dụ `cinema_db.showtime.movie_id` hay `booking_db.booking.showtime_id` chỉ là cột `BIGINT NOT NULL`, tính toàn vẹn tham chiếu được đảm bảo ở tầng ứng dụng (gRPC/REST validation + Saga).

### 4.1. Cuộc chiến Khóa chính: `BIGSERIAL` vs `UUID`

Quan sát kỹ sự phân tách cực kỳ có chủ đích trong dự án:
- **Dùng `BIGSERIAL` (64-bit auto-increment integer):** `movie`, `cinema`, `hall`, `seat`, `showtime` (nhóm Master Data / Catalog).
- **Dùng `UUID` (128-bit):** `booking`, `payment`, `outbox_event`, `processed_event` (nhóm Transactional & Distributed Events).

| Tiêu chí | `BIGSERIAL` (`movie`, `cinema`, `showtime`) | `UUID` (`booking`, `payment`, `outbox_event`) |
| :--- | :--- | :--- |
| **Kích thước lưu trữ** | **8 bytes** — B-Tree Index gọn, nhét được nhiều khóa trên 1 trang 8KB, cache Hit Ratio cao. | **16 bytes** (gấp đôi) — kéo theo mọi Secondary Index và FK đều phình to. |
| **Hiệu năng ghi (B-Tree Fragmentation)** | **Cực tốt (Append-only):** ID tăng dần nên luôn chèn vào trang lá (leaf page) cuối cùng, không gây chia trang (page split). | **UUIDv4 (ngẫu nhiên) gây Index Fragmentation:** Chèn lung tung vào giữa cây B-Tree → liên tục gây **Page Split**, tăng Write Amplification và phình dung lượng index (bloat). |
| **Bảo mật URL & Lộ thông tin kinh doanh** | **Dễ đoán (Enumeration/IDOR):** Với `/api/movies/1` thì hoàn toàn ổn vì phim là dữ liệu công khai, thậm chí đẹp URL/SEO. | **Chống đoán ID tuyệt đối:** Nếu dùng số tăng dần cho `/api/bookings/10520`, đối thủ chỉ cần đặt 1 vé sáng và 1 vé tối là tính ra chính xác doanh thu ngày của rạp, hoặc quét thử `10519` để dò lỗ hổng IDOR. |
| **Sinh ID phía ứng dụng / Phân tán** | Phải chờ DB cấp ID mới biết giá trị (khó tạo trước event/aggregate ID). | App sinh được ngay trong Java (`UUID.randomUUID()`), giúp gắn `booking_id` vào `outbox_event` hay Redis lock trước khi flush xuống DB. |

> **Điểm cộng phỏng vấn Senior/Mid+:** Khi được hỏi nhược điểm của `UUIDv4` trên `booking` và `payment` khi bảng lên hàng chục triệu dòng, hãy đề xuất **UUIDv7** (chuẩn RFC 9562 — 48 bit đầu là Unix Timestamp theo millisecond, phần sau là random). UUIDv7 giữ nguyên kích thước 16 bytes chuẩn cột `UUID` của PostgreSQL, vẫn khó đoán như UUIDv4, nhưng **tăng dần theo thời gian** nên triệt tiêu gần như hoàn toàn hiện tượng B-Tree Page Split!

### 4.2. Kiểu dữ liệu, Ràng buộc & Denormalization có chủ đích

#### a) `TIMESTAMPTZ` vs `TIMESTAMP`
Toàn bộ các cột thời điểm (`created_at`, `updated_at`, `start_time`, `end_time`, `expires_at`, `published_at`, `lock_until`) trong 4 service đều dùng **`TIMESTAMPTZ`** (`TIMESTAMP WITH TIME ZONE`), tuyệt đối không dùng `TIMESTAMP` (without time zone):
- **Hiểu đúng bản chất PostgreSQL:** `TIMESTAMPTZ` **không** lưu tên múi giờ vào đĩa! Nó chuyển mọi đầu vào sang **UTC (microsecond từ 2000-01-01)** để lưu trữ thống nhất (8 bytes), và khi đọc ra sẽ quy đổi theo timezone của phiên kết nối (mà ta đã cố định là `UTC` qua `hibernate.jdbc.time_zone: UTC`).
- Nếu dùng `TIMESTAMP` thường: cùng một chuỗi `'2026-12-20 19:00:00'` sẽ trở nên mơ hồ khi server ở Singapore (+08), rạp ở Hà Nội (+07) hay container Docker mặc định ở UTC (+00) — dẫn tới lỗi hiển thị sai giờ chiếu hoặc hết hạn giữ ghế sớm 7 tiếng!
- Riêng `movie.release_date` dùng **`DATE`** vì ngày phát hành phim là ngày lịch thuần túy, không phụ thuộc giờ phút hay múi giờ.

#### b) `NUMERIC` / `BigDecimal` vs `DOUBLE PRECISION` (`FLOAT`)
Đối chiếu trực tiếp 3 bảng thật trong codebase:
```sql
-- cinema-service: giá vé VND không có xu lẻ -> scale = 0
base_price   NUMERIC(12, 0) NOT NULL

-- booking-service & payment-service: hỗ trợ đa tiền tệ (tương lai USD/EUR có 2 chữ số thập phân)
total_amount NUMERIC(15, 2) NOT NULL
amount       NUMERIC(15, 2) NOT NULL

-- movie-service: điểm đánh giá trung bình 8.6 -> KHÔNG phải tiền tệ
rating       DOUBLE PRECISION NOT NULL DEFAULT 0.0
```
- **Tại sao CẤM dùng `FLOAT` / `DOUBLE PRECISION` cho tiền tệ?** Vì kiểu dấu phẩy động nhị phân IEEE 754 không biểu diễn chính xác phân số thập phân: trong máy tính `0.1 + 0.2 = 0.30000000000000004`. Cộng dồn vài nghìn hóa đơn sẽ lệch đối soát kế toán.
- `NUMERIC(p, s)` (map sang `java.math.BigDecimal`) lưu chính xác từng chữ số thập phân (exact numeric), đảm bảo thanh toán và báo cáo tài chính không sai dù 1 đồng.

#### c) `ON DELETE CASCADE` vs `ON DELETE RESTRICT`
Quan sát sự phân biệt rạch ròi giữa **dữ liệu phụ thuộc thuần túy (Composition)** và **dữ liệu lịch sử/nghiệp vụ (Reference)** trong schema:
- **`ON DELETE CASCADE`** — dùng khi bảng con vô nghĩa nếu bảng cha biến mất:
  - `movie_genre.movie_id` & `movie_cast.movie_id` → xóa phim là xóa luôn thể loại & danh sách diễn viên đi kèm.
  - `hall.cinema_id` & `seat.hall_id` → xóa rạp/phòng chiếu thì sơ đồ ghế vật lý của phòng đó không thể tồn tại độc lập.
  - `booking_seat.booking_id` → chi tiết ghế thuộc đơn đặt vé đó.
- **`ON DELETE RESTRICT`** (và mặc định `NO ACTION`) — dùng làm **chốt chặn an toàn chống xóa nhầm dữ liệu sống**:
  - `showtime.hall_id REFERENCES hall(id) ON DELETE RESTRICT`: **Không cho phép** admin xóa một phòng chiếu nếu phòng đó đã/đang có suất chiếu (`showtime`). Nếu dùng `CASCADE` ở đây, một cú click nhầm "Xóa phòng 1" sẽ thổi bay toàn bộ lịch chiếu đã bán vé!
  - `sold_seat.booking_id REFERENCES booking(id)`: Không bật `CASCADE` để ngăn việc xóa bản ghi `booking` vô tình làm giải phóng ghế đã bán.

#### d) Denormalization (Phi chuẩn hóa) có chủ đích
Nhìn vào `cinema-service/V1__init.sql` và `booking-service/V1__init.sql`:
```sql
-- cinema-service: lưu dư movie_title, poster_url ngay trong showtime
CREATE TABLE showtime (
    ...
    movie_id    BIGINT NOT NULL,
    movie_title VARCHAR(255) NOT NULL,
    poster_url  VARCHAR(500) NOT NULL,
    ...
);

-- booking-service: lưu dư movie_title, cinema_name, hall_name, start_time ngay trong booking
CREATE TABLE booking (
    ...
    showtime_id  BIGINT NOT NULL,
    movie_title  VARCHAR(255) NOT NULL,
    cinema_name  VARCHAR(255) NOT NULL,
    hall_name    VARCHAR(100) NOT NULL,
    start_time   TIMESTAMPTZ NOT NULL,
    ...
);
```
Hai lý do kỹ thuật xuất sắc (rất dễ ghi điểm phỏng vấn Microservices):
1. **Triệt tiêu N+1 Network Call & tăng tính sẵn sàng (Availability):** Khi user mở trang *"Vé của tôi"* (`GET /api/bookings`), `booking-service` chỉ cần 1 câu `SELECT` từ `booking_db` là trả đủ tên phim, tên rạp, phòng chiếu, giờ chiếu — **không phải gọi gRPC/HTTP sang `cinema-service` và `movie-service`**. Ngay cả khi `movie-service` đang bảo trì, khách vẫn mở được mã QR vé để vào rạp!
2. **Bảo toàn Snapshot lịch sử (Point-in-time Accuracy):** Nếu 6 tháng sau rạp `"CGV Vincom Bà Triệu"` đổi tên hoặc phòng chiếu bị sửa tên, hóa đơn/vé cũ trong bảng `booking` vẫn phản ánh trung thực tên rạp tại thời điểm khách mua vé.

### 4.3. Giải phẫu `SELECT setval(...)` trong `V2__seed.sql` (Sequence Internals)

Ở cuối `movie-service/.../V2__seed.sql` và `cinema-service/.../V2__seed.sql`, ta thấy dòng SQL cực kỳ quan trọng này:

```sql
-- movie-service/src/main/resources/db/migration/V2__seed.sql
INSERT INTO movie (id, title, ...) VALUES (1, 'Mai', ...), ..., (10, 'Inside Out 2...', ...);

SELECT setval(
    pg_get_serial_sequence('movie', 'id'),
    (SELECT COALESCE(MAX(id), 1) FROM movie),
    true
);
```

**Tại sao phải có dòng này? Nếu xóa đi thì chuyện gì xảy ra?**
1. Khi bạn khai báo `id BIGSERIAL`, PostgreSQL ngầm tạo một đối tượng **Sequence** tên `movie_id_seq` (bắt đầu từ `1`) và gắn `DEFAULT nextval('movie_id_seq')` cho cột `id`.
2. Trong `V2__seed.sql`, ta chèn **tường minh giá trị `id` từ `1` đến `10`** (để `cinema-service` seed suất chiếu khớp cố định mà không cần gọi mạng lúc boot). Khi `INSERT` truyền thẳng giá trị `id`, PostgreSQL **KHÔNG gọi `nextval()`**, nên bộ đếm `movie_id_seq` vẫn nằm im ở vị trí `1`!
3. Ngay khi admin dùng API `POST /api/movies` tạo phim thứ 11 (không truyền `id`), PostgreSQL gọi `nextval('movie_id_seq')` → trả về **`1`** → nổ ngay lỗi:
   `ERROR: duplicate key value violates unique constraint "movie_pkey" DETAIL: Key (id)=(1) already exists.`
4. **Giải thích 3 tham số của `setval(seq_name, value, is_called)`:**
   - `pg_get_serial_sequence('movie', 'id')`: Tự động tìm đúng tên sequence gắn với cột `id` (tránh hardcode `'movie_id_seq'`).
   - `COALESCE(MAX(id), 1)`: Lấy ID lớn nhất hiện có (`10`), phòng trường hợp bảng rỗng thì fallback về `1`.
   - `true` (`is_called = true`): Báo cho PostgreSQL rằng giá trị `10` **đã được dùng rồi**, nên lần gọi `nextval()` kế tiếp phải trả về **`11`** (nếu truyền `false`, lần kế tiếp sẽ trả về `10` và vẫn bị trùng!).

### 4.4. Giải phẫu các bảng Hạ tầng Phân tán (Distributed Patterns trong Schema)

Đây là phần "đắt giá" nhất của `booking-service` và `payment-service` — mỗi bảng giải quyết một bài toán kinh điển của hệ thống phân tán:

#### 1. `outbox_event` & Sức mạnh của Partial Index (`WHERE published_at IS NULL`)
```sql
CREATE TABLE outbox_event (
    id            UUID PRIMARY KEY,
    aggregate_id  VARCHAR(100) NOT NULL,
    event_type    VARCHAR(100) NOT NULL,
    topic         VARCHAR(200) NOT NULL,
    payload       TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;
```
- **Vai trò (Transactional Outbox Pattern):** Giải quyết bài toán **Dual-Write** giữa PostgreSQL và Kafka. Thay vì commit DB xong mới gửi Kafka (nếu crash ở giữa thì mất event), service lưu `booking` và lưu `outbox_event` trong **cùng 1 local DB transaction**. Một background relay job sẽ poll các dòng `published_at IS NULL`, đẩy sang Kafka rồi cập nhật `published_at = now()`.
- **Tại sao Partial Index lại thiên tài ở đây?** Sau 1 năm vận hành, bảng `outbox_event` có 10 triệu dòng, nhưng tại bất kỳ giây nào chỉ có khoảng **50 dòng chưa gửi (`published_at IS NULL`)**. Nếu đánh index thường trên `(published_at, created_at)`, index sẽ phình lên hàng trăm MB chứa cả 10 triệu dòng đã gửi. Nhờ mệnh đề **`WHERE published_at IS NULL`**, PostgreSQL **chỉ đưa các dòng chưa gửi vào B-Tree Index** — ngay khi `published_at` được cập nhật khác `NULL`, dòng đó tự động biến khỏi index! Kết quả: index luôn nhỏ cỡ vài KB, nằm gọn trong RAM, query poll chạy dưới 1ms.
- *Tương tự trong `booking-service`*, ta cũng có một Partial Index cực thông minh khác cho job hủy vé hết hạn:
  ```sql
  CREATE INDEX idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING';
  ```
  99% bản ghi trong bảng `booking` là `CONFIRMED` hoặc `EXPIRED`/`CANCELLED`, chỉ một phần rất nhỏ đang `PENDING` chờ thanh toán → Partial Index giúp job quét hết hạn mỗi 5 giây siêu nhẹ.

#### 2. `processed_event` — Idempotent Kafka Consumer (Inbox Pattern)
```sql
CREATE TABLE processed_event (
    event_id      UUID PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
```
- Kafka đảm bảo **At-Least-Once Delivery** (một message có thể bị giao trùng khi consumer rebalance hoặc crash trước khi commit offset).
- Khi `booking-service` hay `payment-service` nhận một event từ Kafka, trong cùng transaction xử lý nghiệp vụ, nó thực hiện `INSERT INTO processed_event (event_id) VALUES (:id)` (hoặc kiểm tra tồn tại). Nếu event đã được xử lý trước đó, ràng buộc `PRIMARY KEY` chặn lại ngay → đảm bảo **tính lũy đẳng (Idempotency)** tuyệt đối, không bao giờ trừ tiền hay xác nhận vé 2 lần.

#### 3. `shedlock` — Distributed Scheduler Lock
```sql
CREATE TABLE shedlock (
    name       VARCHAR(64) PRIMARY KEY,
    lock_until TIMESTAMPTZ NOT NULL,
    locked_at  TIMESTAMPTZ NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
```
- Khi `booking-service` chạy 3 Pod, các tác vụ `@Scheduled` (như quét booking `PENDING` hết hạn mỗi 5 giây, hay xả hàng chờ `queue-admit` mỗi 1 giây) sẽ cùng kích hoạt trên cả 3 Pod.
- ShedLock dùng bảng `shedlock` trong DB làm khóa phân tán: chỉ 1 Pod chèn/cập nhật thành công dòng có `name = 'expireBookings'` khi `lock_until <= now()` mới được chạy job. Nếu Pod đó chết giữa chừng, sau khi qua mốc `lock_until` (`lockAtMostFor`), Pod khác tự động tiếp quản — không bị deadlock vĩnh viễn.

#### 4. `sold_seat` — Tuyến phòng thủ cuối cùng chống Double-Selling
```sql
CREATE TABLE sold_seat (
    id          BIGSERIAL PRIMARY KEY,
    showtime_id BIGINT NOT NULL,
    seat_code   VARCHAR(16) NOT NULL,
    booking_id  UUID NOT NULL REFERENCES booking(id),
    sold_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)
);
```
- **Tại sao đã có Redis Distributed Lock giữ ghế rồi mà vẫn cần bảng `sold_seat` với `UNIQUE (showtime_id, seat_code)`?**
- Trong hệ thống phân tán, **Redis lock không bao giờ là đảm bảo 100% (chỉ là best-effort optimization)**: có thể xảy ra GC Pause (Stop-The-World) làm lock hết TTL, hoặc Redis failover bất đồng bộ (Master chết trước khi replicate key sang Replica → Slave lên làm Master và cấp lock trùng cho người thứ 2).
- `UNIQUE (showtime_id, seat_code)` tại PostgreSQL (ACID) là **Last Line of Defense**: dù chuyện gì xảy ra ở tầng Redis hay tầng App, hai giao dịch cùng xác nhận ghế `E5` của suất chiếu `42` chắc chắn sẽ có **1 giao dịch thành công và 1 giao dịch nhận `DataIntegrityViolationException` (SQLSTATE `23505`)** → tuyệt đối không bao giờ bán 1 ghế cho 2 khách!

#### 5. `idempotency_key` & `webhook_event` trong `payment-service`
```sql
-- Chống user bấm nút "Thanh toán" 2 lần hoặc mạng lag retry POST /api/payments
CREATE TABLE idempotency_key (
    key           VARCHAR(200) NOT NULL,
    user_id       VARCHAR(100) NOT NULL,
    request_hash  VARCHAR(64) NOT NULL,
    response_body TEXT,
    status_code   INT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (key, user_id)
);

-- Chống Payment Gateway (VNPay/MoMo/Stripe) gọi lại webhook nhiều lần
CREATE TABLE webhook_event (
    transaction_ref VARCHAR(100) PRIMARY KEY,
    booking_id      UUID NOT NULL,
    status          VARCHAR(20) NOT NULL,
    received_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
```
- **Chi tiết tinh tế #1 — Tại sao `PRIMARY KEY (key, user_id)` thay vì chỉ `PRIMARY KEY (key)`?**
  - Cô lập theo phạm vi người dùng (Tenant/User Isolation): nếu User A và User B vô tình sinh cùng một key (ví dụ client bug dùng chuỗi đơn giản), hay User B cố tình gửi `Idempotency-Key` của User A, hệ thống không bao giờ trả nhầm `response_body` thanh toán của User A cho User B!
- **Chi tiết tinh tế #2 — Cột `request_hash VARCHAR(64)` (SHA-256) dùng để làm gì?**
  - Nếu client gửi lại đúng `Idempotency-Key` cũ nhưng **đổi payload** (ví dụ đổi `booking_id` hoặc đổi số tiền), server so sánh `request_hash` thấy khác → lập tức trả lỗi **`422 Unprocessable Entity` / `409 Conflict`** thay vì âm thầm trả về kết quả cũ gây hiểu nhầm nghiêm trọng.
- **Chi tiết tinh tế #3 — `webhook_event` & `payment.booking_id UNIQUE`:**
  - Cổng thanh toán luôn retry webhook nếu chưa nhận HTTP 200. Khóa chính `transaction_ref` trên `webhook_event` đảm bảo mỗi giao dịch từ cổng thanh toán chỉ được xử lý 1 lần. Song song đó, `booking_id UUID NOT NULL UNIQUE` trên bảng `payment` ngăn việc tạo 2 bản ghi thanh toán song song cho cùng 1 đơn đặt vé.
- **Chi tiết tinh tế #4 — Cột `version BIGINT NOT NULL DEFAULT 0`** trên cả `booking` và `payment`:
  - Phục vụ **Optimistic Locking (`@Version` trong JPA)**. Khi 2 luồng cập nhật cùng 1 `booking` (ví dụ: luồng Webhook báo thanh toán thành công đúng tích tắc luồng Scheduler đánh dấu `EXPIRED`), Hibernate sinh câu `UPDATE booking SET status = ..., version = 1 WHERE id = ? AND version = 0`. Chỉ 1 luồng cập nhật được `1 row`, luồng kia nhận `0 rows` → ném `ObjectOptimisticLockingFailureException`, tránh ghi đè mù (Lost Update).

---

## Chương 5: 3 Sự cố Flyway thực tế trên Production & Cách xử lý

### Sự cố 1: `Validate failed: Migration checksum mismatch for migration version 1`
- **Tình huống:** Một dev thấy bảng `movie` thiếu 1 index hoặc sửa lỗi chính tả comment trong file `V1__init.sql` (vốn đã chạy trên Staging/Production từ tuần trước) rồi đẩy code lên. Khi deploy, toàn bộ Pod crash ngay lúc khởi động.
- **Nguyên nhân:** Checksum CRC32 mới của `V1__init.sql` trong file `.jar` khác với cột `checksum` đã lưu trong `flyway_schema_history`.
- **Cách xử lý chuẩn:**
  1. **99% trường hợp (thay đổi schema/data):** Khôi phục (`git checkout`) file `V1__init.sql` về đúng bản gốc; tạo file **mới** `V3__add_missing_index.sql` để bổ sung thay đổi (quy tắc vàng: **Versioned migration là bất biến — Immutable**).
  2. **1% ngoại lệ** (ví dụ thay đổi chỉ là comment/formatting đã lỡ merge hoặc bạn buộc phải đồng bộ metadata sau khi đã kiểm chứng 100% DB khớp): Chạy lệnh `flyway repair` (qua CLI/Gradle/Maven với quyền admin có review) để cập nhật lại checksum trong bảng `flyway_schema_history`. **Tuyệt đối không bật `spring.flyway.validate-on-migrate: false` trên Production** để né lỗi!

### Sự cố 2: 2 Dev trên 2 nhánh Git cùng tạo file `V3__...sql`
- **Tình huống:** Dev A làm tính năng Voucher tạo `V3__add_voucher.sql` (đã deploy lên Staging). Cùng lúc đó Dev B làm tính năng Loyalty tạo `V3__add_loyalty_points.sql`. Khi merge nhánh B vào `main`, trong folder có 2 file cùng version `V3` → Flyway nổ lỗi: `Found more than one migration with version 3`. Hoặc nếu Dev B đổi thành `V2.5` sau khi Staging đã lên `V3`, Flyway báo lỗi `Detected resolved migration not applied to database` (Out-of-order).
- **Cách xử lý & Phòng tránh triệt để:**
  - **Nếu nhánh B chưa chạy trên bất kỳ môi trường shared nào:** Đổi tên file của Dev B thành `V4__add_loyalty_points.sql` trước khi merge (đơn giản, sạch sẽ nhất).
  - **Nếu nhánh A đã chạy `V4` trên Staging mà nhánh B có `V3`:** Tuyệt đối cẩn trọng trước khi nghĩ tới `spring.flyway.out-of-order: true` (chỉ bật tạm nếu `V3` độc lập hoàn toàn với `V4`, vì `out-of-order` rất dễ làm hỏng thứ tự phụ thuộc ở môi trường mới). Tốt hơn là renumber `V3` → `V5` trước khi merge.
  - **Phòng ngừa ở team đông người (Best Practice):** Chuyển từ số thứ tự `V1, V2, V3` sang **Timestamp Versioning** như `V202612201430__add_voucher.sql` (`yyyyMMddHHmm`) + thêm bước kiểm tra trên CI Pipeline (chạy Flyway trên PostgreSQL container rỗng cho mỗi Pull Request).

### Sự cố 3: Thêm Index trên bảng 10 triệu dòng làm treo toàn bộ Production (`CREATE INDEX CONCURRENTLY`)
- **Tình huống:** Bảng `booking` đã lên 10 triệu dòng. Bạn viết `V5__add_idx_booking_email.sql`:
  ```sql
  CREATE INDEX idx_booking_user_email ON booking (user_email);
  ```
  Bạn deploy lên Production. Lập tức API đặt vé treo cứng 3 phút, timeout 504 hàng loạt!
- **Nguyên nhân:** Câu `CREATE INDEX` thông thường trong PostgreSQL xin **`SHARE` lock** trên bảng `booking` trong suốt thời gian quét 10 triệu dòng để dựng cây B-Tree. `SHARE` lock cho phép `SELECT`, nhưng **CHẶN TOÀN BỘ `INSERT`, `UPDATE`, `DELETE`**!
- **Giải pháp chuẩn PostgreSQL:** Dùng **`CREATE INDEX CONCURRENTLY`** — chỉ xin `SHARE UPDATE EXCLUSIVE` lock, cho phép đọc và ghi diễn ra bình thường song song với quá trình dựng index (đổi lại chạy chậm hơn khoảng 1.5–2x vì phải quét bảng 2 lượt).
- **Cái bẫy kinh điển giữa Flyway và `CONCURRENTLY`:**
  - PostgreSQL **CẤM** chạy `CREATE INDEX CONCURRENTLY` bên trong một transaction block (`ERROR: CREATE INDEX CONCURRENTLY cannot run inside a transaction block`).
  - Trong khi đó, Flyway mặc định bọc mỗi file `.sql` trong 1 transaction!
  - **Cách xử lý chuẩn:**
    1. Tách câu lệnh `CONCURRENTLY` ra **một file migration riêng biệt** (không gộp chung với các DDL khác).
    2. Với Flyway hiện đại (Flyway 9+ / 10+ có sẵn trong Spring Boot 3.x), Flyway tự phát hiện câu lệnh `CONCURRENTLY` trên PostgreSQL để chạy **non-transactional** (hoặc khai báo tường minh bằng file cấu hình đi kèm `V5__add_idx_booking_email.sql.conf` chứa `executeInTransaction=false`).
    3. Thêm `IF NOT EXISTS` và lưu ý: nếu `CREATE INDEX CONCURRENTLY` bị lỗi giữa chừng (ví dụ vi phạm unique hoặc bị kill), PostgreSQL để lại một index ở trạng thái **`INVALID`** (không dùng cho query nhưng vẫn tốn công cập nhật khi ghi). Bạn cần kiểm tra bằng `SELECT indexrelid::regclass FROM pg_index WHERE NOT indisvalid;` và `DROP INDEX CONCURRENTLY` trước khi tạo lại.

---

## Chương 6: 10 Câu hỏi phỏng vấn sâu (Chuẩn Backend 2 năm KN) + Checklist tự luyện

### Câu 1: Tại sao dự án của bạn dùng `ddl-auto: validate` thay vì `update` hay `none`?
- **Đáp án mẫu:** Em dùng Flyway để kiểm soát toàn bộ thay đổi schema qua Git, có code review và chạy giống hệt nhau từ Dev → Staging → Prod. `ddl-auto: update` bị cấm vì không quản lý được đổi tên cột, không xóa cột rác, không dùng được tính năng đặc thù của PostgreSQL (Partial Index, `CONCURRENTLY`, `setval`) và có thể lock bảng bất ngờ. Em chọn `validate` thay vì `none` để có cơ chế **fail-fast**: ngay khi app khởi động, Hibernate đối chiếu toàn bộ `@Entity` với schema thật sau khi Flyway chạy xong; nếu dev quên viết migration cho 1 field mới, app dừng ngay lúc deploy chứ không để lọt lỗi 500 lên Production.
- **Câu hỏi vặn (Follow-up):** *Hibernate `validate` chạy trước hay Flyway chạy trước? Nếu muốn bỏ qua một cột không có trong Entity thì `validate` có báo lỗi không?*
  - **Trả lời:** Trong Spring Boot, `FlywayMigrationInitializer` luôn chạy trước `EntityManagerFactory`, nên Flyway migrate xong rồi Hibernate mới `validate`. Lưu ý quan trọng: `validate` chỉ kiểm tra **từ Entity sang DB** (mọi field được map trong `@Entity` phải có cột tương ứng đúng kiểu trong DB), nên nếu DB có cột dư (như trong bước Expand của Expand-and-Contract), `validate` **KHÔNG** báo lỗi!

### Câu 2: Khi scale lên 5 Pod trên Kubernetes, làm sao Flyway không chạy trùng migration?
- **Đáp án mẫu:** Trên PostgreSQL, Flyway dùng **Session-level Advisory Lock** (`pg_try_advisory_lock`). Pod đầu tiên lấy được lock sẽ chạy các migration còn thiếu và ghi vào `flyway_schema_history`, 4 Pod còn lại chờ đến khi lock được nhả, đọc lại bảng lịch sử thấy đã ở version mới nhất rồi tiếp tục boot. Nếu Pod giữ lock bị crash đột ngột, kết nối TCP đóng lại và PostgreSQL tự động giải phóng advisory lock.
- **Câu hỏi vặn:** *Nếu migration chạy mất 5 phút trên bảng lớn, chạy Flyway trong App Pod lúc startup có vấn đề gì trên Kubernetes?*
  - **Trả lời:** Có 2 rủi ro lớn: (1) `startupProbe` / `livenessProbe` của Kubernetes có thể tưởng Pod bị treo rồi giết Pod giữa chừng; (2) nếu có 10 Pod cùng chờ lock sẽ tốn tài nguyên chờ đợi. Giải pháp tốt hơn cho hệ thống lớn là chạy Flyway trong **Kubernetes Job (Helm Pre-Upgrade Hook)** hoặc **InitContainer** trước khi rollout App Pod.

### Câu 3: So sánh hành vi khi một file migration Flyway lỗi ở câu lệnh thứ 3/5 trên PostgreSQL và MySQL?
- **Đáp án mẫu:** PostgreSQL hỗ trợ **Transactional DDL**, nên khi Flyway bọc cả file trong 1 transaction và câu lệnh số 3 lỗi, PostgreSQL tự động `ROLLBACK` sạch sẽ cả câu 1 và câu 2 — DB không bị trạng thái nửa vời. Ngược lại, MySQL thực hiện **Implicit Commit** sau mỗi câu DDL, nên câu 1 và 2 đã áp dụng vĩnh viễn vào DB, còn `flyway_schema_history` đánh dấu version đó `success = false` (dirty). Trên MySQL phải can thiệp thủ công để hoàn tác câu 1-2 rồi chạy `flyway repair`.
- **Câu hỏi vặn:** *Vậy trên PostgreSQL có trường hợp nào Flyway KHÔNG chạy trong transaction không?*
  - **Trả lời:** Có! Ví dụ `CREATE INDEX CONCURRENTLY`, `DROP INDEX CONCURRENTLY`, hoặc `ALTER TYPE ... ADD VALUE` (ở các phiên bản PostgreSQL cũ). Những lệnh này PostgreSQL cấm nằm trong transaction block nên phải chạy non-transactional.

### Câu 4: Làm thế nào để đổi tên một cột trên bảng có traffic liên tục trong Kubernetes Rolling Update mà Zero-Downtime?
- **Đáp án mẫu:** Áp dụng mẫu **Expand-and-Contract** qua 4 bước: (1) **Expand**: thêm cột mới cho phép `NULL` (Pod v1 & v2 đều tương thích); (2) **Dual-Write & Backfill**: deploy v2 ghi đồng thời cả 2 cột và chạy script backfill dữ liệu cũ theo từng batch nhỏ để tránh lock/bloat; (3) **Switch Read & Constrain**: deploy v3 chỉ dùng cột mới, áp dụng `CHECK (col IS NOT NULL) NOT VALID` rồi `VALIDATE CONSTRAINT` để không chặn đọc/ghi; (4) **Contract**: khi 100% Pod cũ đã tắt và hết cửa sổ rollback, mới `DROP COLUMN` cột cũ.
- **Câu hỏi vặn:** *Nếu chỉ cần thêm 1 cột `NOT NULL` có giá trị mặc định `'VND'` trên PostgreSQL 16 thì có cần 4 bước không?*
  - **Trả lời:** Không cần 4 bước phức tạp! Từ PostgreSQL 11+, `ADD COLUMN ... NOT NULL DEFAULT 'VND'` chỉ cập nhật metadata tức thì (không rewrite bảng), và Pod v1 khi `INSERT` bỏ qua cột mới vẫn tự nhận `'VND'`. Chỉ cần set `lock_timeout` ngắn khi chạy để không bị xếp hàng chờ `ACCESS EXCLUSIVE` lock làm tắc các query khác.

### Câu 5: Tại sao trong `cinema-booking` bạn dùng `BIGSERIAL` cho `movie`/`showtime` nhưng lại dùng `UUID` cho `booking`/`payment`?
- **Đáp án mẫu:** `movie`, `cinema`, `showtime` là dữ liệu danh mục công khai (catalog), ưu tiên gọn nhẹ (8 bytes), B-Tree index tuần tự không phân mảnh và URL thân thiện. Ngược lại, `booking` và `payment` là dữ liệu giao dịch nhạy cảm: dùng `UUID` ngăn tấn công dò ID (IDOR/Enumeration), không để lộ tổng sản lượng vé bán ra cho đối thủ, đồng thời cho phép ứng dụng tự sinh ID trước khi ghi DB để liên kết với `outbox_event` hay Redis lock.
- **Câu hỏi vặn:** *Nhược điểm hiệu năng lớn nhất của `UUID` (v4) trên PostgreSQL là gì và cách khắc phục?*
  - **Trả lời:** `UUIDv4` hoàn toàn ngẫu nhiên nên khi insert vào B-Tree Primary Key sẽ nhảy lung tung vào các trang lá ở giữa, gây **Page Split**, tăng disk I/O (write amplification) và phình dung lượng index (index bloat). Cách khắc phục hiệu quả nhất hiện nay là chuyển sang sinh **UUIDv7** (tăng dần theo timestamp) ở tầng ứng dụng (ví dụ thư viện `uuid-creator`) mà không cần đổi kiểu cột `UUID` trong PostgreSQL.

### Câu 6: Giải thích cách Partial Index hoạt động trên bảng `outbox_event` và `booking` trong dự án của bạn?
- **Đáp án mẫu:** Trên bảng `outbox_event`, em đánh `CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;`. Vì 99.9% event sau khi relay sang Kafka đều có `published_at IS NOT NULL`, chúng tự động bị loại khỏi index này. Index luôn chỉ chứa vài chục đến vài trăm dòng đang chờ gửi, kích thước cực nhỏ, nằm hoàn toàn trong `shared_buffers` nên polling cực nhanh. Tương tự, bảng `booking` đánh Partial Index `WHERE status = 'PENDING'` cho job quét đơn hết hạn.
- **Câu hỏi vặn:** *Để PostgreSQL Query Planner chịu dùng Partial Index này, câu lệnh SQL `SELECT` bắt buộc phải có điều kiện gì?*
  - **Trả lời:** Mệnh đề `WHERE` của câu query bắt buộc phải **khớp (hoặc suy diễn được)** đúng điều kiện của Partial Index — tức là phải có `WHERE published_at IS NULL` (hoặc `WHERE status = 'PENDING'`). Nếu query không ghi điều kiện này, PostgreSQL sẽ bỏ qua Partial Index và thực hiện Sequential Scan!

### Câu 7: Nếu xóa dòng `SELECT setval(...)` ở cuối `V2__seed.sql`, chuyện gì sẽ xảy ra khi hệ thống chạy?
- **Đáp án mẫu:** Vì `V2__seed.sql` truyền tường minh `id` từ 1 đến 10 nên sequence ngầm `movie_id_seq` không tự tăng mà vẫn đứng ở 1. Ngay lần đầu tiên API `POST /api/movies` tạo phim mới, PostgreSQL gọi `nextval('movie_id_seq')` lấy ra `1` và nổ ngay lỗi `duplicate key value violates unique constraint "movie_pkey"`. Hàm `setval(..., MAX(id), true)` đồng bộ lại bộ đếm sequence về 10 với cờ `is_called = true` để lần sinh tiếp theo ra 11.
- **Câu hỏi vặn:** *Tại sao `setval` lại dùng `COALESCE(MAX(id), 1)` thay vì chỉ `MAX(id)`? Nếu bảng rỗng thì tham số thứ 3 (`true` hay `false`) có ảnh hưởng gì?*
  - **Trả lời:** Nếu bảng rỗng, `MAX(id)` trả về `NULL`, mà `setval(..., NULL, ...)` không reset sequence như ý. Dùng `COALESCE(MAX(id), 1)` tránh lỗi `NULL`. Nếu bảng thực sự rỗng và truyền `(1, true)` thì bản ghi đầu tiên sẽ bắt đầu từ `2`; trong seed file này bảng chắc chắn có 10 dòng nên `MAX(id) = 10` và `true` là hoàn toàn chính xác.

### Câu 8: Đã có Redis Distributed Lock giữ ghế rồi, tại sao vẫn cần bảng `sold_seat` với `UNIQUE (showtime_id, seat_code)`?
- **Đáp án mẫu:** Redis lock chỉ là tầng tối ưu để từ chối sớm request trùng lặp ở tốc độ cao, không thể đảm bảo 100% tính nhất quán tuyệt đối vì rủi ro GC pause làm hết hạn lock, network partition hoặc mất key khi Redis Master failover bất đồng bộ. Ràng buộc `UNIQUE (showtime_id, seat_code)` trong PostgreSQL mới là **nguồn chân lý cuối cùng (ACID guarantee)**: ở mức database, không bao giờ tồn tại 2 bản ghi `sold_seat` cho cùng 1 ghế của cùng 1 suất chiếu.
- **Câu hỏi vặn:** *Khi `UNIQUE` constraint bị vi phạm, bạn xử lý thế nào ở tầng Spring Boot để không trả lỗi 500 xấu xí cho user?*
  - **Trả lời:** Em bắt `DataIntegrityViolationException` (kiểm tra constraint name `uq_sold_seat_showtime_code` hoặc PostgreSQL SQLSTATE `23505`), rollback transaction và chuyển đổi thành nghiệp vụ rõ ràng (HTTP `409 Conflict` kèm thông báo *"Ghế đã được người khác đặt"*, hoặc kích hoạt luồng hoàn tiền/hủy đơn nếu xảy ra ở bước xác nhận thanh toán).

### Câu 9: Giải thích thiết kế bảng `idempotency_key` với `PRIMARY KEY (key, user_id)` và cột `request_hash` trong `payment-service`?
- **Đáp án mẫu:** `idempotency_key` giúp API thanh toán an toàn trước double-click hoặc network retry. Em dùng khóa chính ghép `(key, user_id)` để cô lập phạm vi theo từng user, tránh va chạm key giữa hai người dùng khác nhau và chống lộ `response_body` chéo user. Cột `request_hash` (SHA-256 của request payload) dùng để phát hiện trường hợp client gửi lại key cũ nhưng thay đổi tham số (như đổi `booking_id` hay số tiền) — khi đó server từ chối ngay với `422`/`409` thay vì trả nhầm response cũ.
- **Câu hỏi vặn:** *Nếu 2 request giống hệt nhau cùng `Idempotency-Key` đến cùng lúc trong cùng 1 millisecond (race condition) thì bảng này xử lý sao?*
  - **Trả lời:** Request 1 chèn trước một dòng placeholder (hoặc khóa qua Redis/DB `INSERT ... ON CONFLICT DO NOTHING`). Request 2 chạm vào `PRIMARY KEY (key, user_id)` trùng ngay: nếu dòng đó đã có `response_body` thì trả về response cũ; nếu `response_body` vẫn `NULL` (Request 1 đang xử lý dở) thì trả về `409 Conflict` (*"Request đang được xử lý, vui lòng thử lại"*).

### Câu 10: Bạn cần thêm một Index trên bảng `payment` có 20 triệu dòng trên Production mà không gây downtime. Bạn viết file Flyway thế nào?
- **Đáp án mẫu:** Em tuyệt đối không dùng `CREATE INDEX` thường vì nó giữ `SHARE` lock chặn toàn bộ `INSERT/UPDATE/DELETE`. Em sẽ tạo một file migration riêng biệt chỉ chứa câu lệnh `CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_payment_created ON payment (created_at);` và đảm bảo Flyway chạy file đó ở chế độ **non-transactional** (Flyway 9+ tự nhận diện trên PostgreSQL hoặc cấu hình file `.sql.conf` với `executeInTransaction=false`). Sau khi chạy xong, em kiểm tra `pg_index.indisvalid` để đảm bảo index hợp lệ 100%.
- **Câu hỏi vặn:** *Nếu một câu `CREATE INDEX CONCURRENTLY` bị lỗi giữa chừng, bạn cần làm gì tiếp theo?*
  - **Trả lời:** Index bị lỗi sẽ nằm lại ở trạng thái `INVALID` (không phục vụ query nhưng vẫn làm chậm thao tác ghi). Phải chạy `DROP INDEX CONCURRENTLY idx_payment_created;` để dọn sạch nó, xử lý nguyên nhân gốc (ví dụ hết disk/timeout/duplicate nếu là unique index), rồi mới chạy tạo lại.

---

### Checklist tự luyện cuối 2 giờ (Tự kiểm tra không nhìn tài liệu)

- [ ] **Bài tập 1 (5 phút):** Vẽ lại bằng tay sơ đồ luồng khởi động từ `SpringApplication.run()` → `HikariCP` → `Flyway` (với `pg_try_advisory_lock`) → `Hibernate validate` khi 3 Pod cùng bật.
- [ ] **Bài tập 2 (10 phút):** Giả sử bạn cần đổi tên cột `cinema.city` thành `cinema.province` trên Production đang có traffic. Hãy viết đầy đủ 3 file migration SQL (`V3`, `V4`, `V5`) theo đúng 4 bước Expand-and-Contract (có dùng `CHECK ... NOT VALID` + `VALIDATE CONSTRAINT`).
- [ ] **Bài tập 3 (10 phút):** Mở `booking-service/src/main/resources/db/migration/V1__init.sql` và tự đọc to giải thích tác dụng của từng bảng (`booking`, `booking_seat`, `sold_seat`, `outbox_event`, `processed_event`, `shedlock`) cùng từng Index trong file đó.
- [ ] **Bài tập 4 (5 phút):** Tự trả lời miệng (như đang phỏng vấn thật) 3 câu hỏi dễ bị gài nhất: (1) PostgreSQL vs MySQL khi migration lỗi giữa chừng, (2) `CREATE INDEX CONCURRENTLY` trong Flyway, và (3) tại sao cần `SELECT setval(...)` trong `V2__seed.sql`.
