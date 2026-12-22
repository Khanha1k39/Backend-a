# NGÀY 14 — Sổ Tay Tổng Ôn & Mock Interview Toàn Chương Database (Master Review Tuần 2)

> **Phạm vi phủ sóng:** Toàn bộ **Ngày 2** + **Tuần 2 (Ngày 8, 9, 10, 11, 12, 13)** — nối liền mạch Flyway & Schema, JPA/Hibernate & N+1/OSIV, `@Transactional`, REST/Validation/`PagedModel`, `movie-service` & `cinema-service`, PostgreSQL Index & `EXPLAIN ANALYZE`, cho tới MVCC, Isolation Levels & Locking trên chính codebase `cinema-booking`.
>
> **Tinh thần sổ tay:** Giải thích dễ hiểu cho người **chưa có kinh nghiệm thực chiến**, nhưng từng câu trả lời sắc bén chuẩn ứng viên **Backend Java Spring Boot ~2 năm kinh nghiệm**.

---

## CHƯƠNG 1: Bản Đồ Tư Duy Tổng Hợp Toàn Chương Database (1 Trang Thông Suốt 7 Ngày)

Đừng học rời rạc từng ngày! Mọi kiến thức từ Ngày 2 đến Ngày 13 thực chất là **một đường ống duy nhất** chạy xuyên suốt từ lúc khách bấm nút trên trình duyệt đến khi từng byte dữ liệu nằm an toàn trên đĩa cứng PostgreSQL:

```mermaid
flowchart TD
    S0["0. Startup: Flyway + ddl-auto validate"] -.-> S7
    S1["1. Client Request (HTTP JSON / Query Params)"] --> S2["2. Controller & REST (Validation, DTO, VIA_DTO)"]
    S2 --> S3["3. Spring AOP Proxy (@Transactional, Rollback, Propagation)"]
    S3 --> S4["4. JPA / Hibernate (L1 Cache, Dirty Checking, N+1, OSIV=false)"]
    S4 --> S5["5. HikariCP Pool (Connection Budget & Anti-Deadlock)"]
    S5 --> S6["6. PostgreSQL Planner & Index (B-Tree, Partial, EXPLAIN)"]
    S6 --> S7["7. PostgreSQL Engine (MVCC xmin/xmax, autovacuum, Locks)"]
```

### Luồng Thực Tế Nối 7 Ngày Học Trên Codebase `cinema-booking`

```text
[Client] ──HTTP──▶ [Controller: MovieController / ShowtimeController / BookingController]
                      │  • @Valid (@NotBlank, @NotEmpty, List<@NotBlank>) -> 400 ProblemDetail
                      │  • Clamp page/size chống DoS; PageSerializationMode.VIA_DTO (PagedModel)
                      ▼
                   [Spring AOP Proxy] ◀── Chặn gọi ngoài (cấm Self-Invocation this.method()!)
                      │  • Mở TX (@Transactional / readOnly=true) -> gắn Connection vào ThreadLocal
                      │  • Quy tắc Rollback (Unchecked tự rollback; Checked cần rollbackFor)
                      │  • Side-effect (Redis/WS/ES) đẩy ra AFTER_COMMIT hoặc Outbox!
                      ▼
                   [Hibernate / Persistence Context] ◀── open-in-view: false (đóng ngay khi rời Service)
                      │  • Dirty Checking (Entity Managed), flush() != commit(), Proxy LAZY (cấm @Data)
                      │  • Diệt N+1: JOIN FETCH / @EntityGraph / @BatchSize / DTO Projection
                      ▼
                   [HikariCP Pool] ──▶ [PostgreSQL 16]
                                          • Flyway V1/V2 + checksum + lock đa pod + Expand-and-Contract
                                          • Index: B-Tree (Leftmost Prefix), Partial, Covering, FK Index
                                          • Planner: EXPLAIN (ANALYZE, BUFFERS), Keyset Pagination
                                          • MVCC (xmin/xmax + autovacuum), Isolation, @Version, SKIP LOCKED
```

### Bảng Cheat Sheet 15 Khái Niệm Cốt Lõi (1 Dòng / 1 Vũ Khí)

| # | Khái niệm | Nhớ nhanh trong đúng 1 dòng | Gắn với `cinema-booking` |
|---|---|---|---|
| 1 | **Flyway + `ddl-auto: validate`** | Flyway giữ độc quyền sửa Schema có lịch sử; Hibernate chỉ đối chiếu khi startup, cấm `update`. | `application.yml`, `V1__init.sql` |
| 2 | **Expand-and-Contract** | Đổi cột/bảng Zero-Downtime khi K8s Rolling Update: Thêm mới → Ghi kép/Backfill → Chuyển đọc → Xóa cũ. | K8s Rolling Update |
| 3 | **`BIGSERIAL` vs `UUID`** | `BIGSERIAL` gọn 8B, tuần tự hợp danh mục; `UUID` chống đoán ID & tạo trước ở app hợp giao dịch. | `movie`/`showtime` vs `booking`/`payment` |
| 4 | **`BigDecimal` & `TIMESTAMPTZ`** | Tiền bắt buộc `NUMERIC`/`BigDecimal` + `RoundingMode` (cấm `double`); giờ lưu UTC `TIMESTAMPTZ`. | `ShowtimeService`, `VIETNAM_ZONE` |
| 5 | **Persistence Context & Dirty Checking** | Cache cấp 1 theo TX tự theo dõi Entity `Managed` và tự sinh `UPDATE` lúc `flush()`, không cần `save()`. | `BookingExpiryService` |
| 6 | **N+1 Query & 4 cách diệt** | 1 query lấy N cha + N query lấy con; trị bằng `JOIN FETCH`, `@EntityGraph`, `@BatchSize`, DTO Projection. | `findByIdWithHallAndCinema`, `Movie.genres` |
| 7 | **`open-in-view: false` (OSIV)** | Đóng Session ngay khi rời `@Service`, không để Controller/Jackson giữ kẹt HikariCP Connection. | Toàn bộ 6 services |
| 8 | **DTO & `VIA_DTO`** | Cấm trả thẳng `@Entity` ra API; bật `VIA_DTO` (Boot 3.3+) để JSON phân trang ổn định qua `PagedModel`. | `MovieDto`, `WebConfig.java` |
| 9 | **AOP Proxy & Self-Invocation** | `@Transactional` chạy qua Proxy bọc Bean; gọi `this.method()` cùng class đi đường tắt bỏ qua Proxy. | `BookingSagaService` → `BookingSagaTxService` |
| 10 | **`REQUIRES_NEW` & `AFTER_COMMIT`** | `REQUIRES_NEW` mượn Connection thứ 2 (coi chừng cạn Pool); gọi Redis/WS/ES phải đợi `AFTER_COMMIT`. | `JdbcIdempotencyStore`, `MovieIndexSyncListener` |
| 11 | **B-Tree & Leftmost Prefix** | Composite Index `(A, B, C)` chỉ ăn từ trái sang phải; đặt cột `=` trước cột khoảng `>`/`BETWEEN`. | `idx_showtime_movie_start` + `idx_showtime_start_time` |
| 12 | **Partial & Covering Index** | Partial Index (`WHERE ...`) lập mục lục tập con nóng; Covering Index đủ cột `SELECT` → `Index Only Scan`. | `idx_outbox_unpublished`, `idx_booking_status_expires` |
| 13 | **`EXPLAIN (ANALYZE, BUFFERS)`** | Khám bệnh SQL thật qua `actual time × loops`, `Rows Removed`, `shared hit/read`, và `external merge Disk`. | `DAY_09` tuning 6 câu SQL thật |
| 14 | **MVCC & `autovacuum`** | Lưu nhiều phiên bản dòng (`xmin`/`xmax`) để đọc-ghi không chặn nhau; `autovacuum` dọn dead tuples. | Toàn bộ PostgreSQL DB |
| 15 | **`@Version` vs `FOR UPDATE` vs `SKIP LOCKED`** | `@Version` check lúc ghi; `FOR UPDATE` khóa lúc đọc; `SKIP LOCKED` cho nhiều pod nhặt hàng đợi song song. | `Booking`, `OutboxRelay`, `sold_seat` |

---

## CHƯƠNG 2: Cách Tự Mock Interview Hiệu Quả (Hướng Dẫn 3 Bước Cho Người Mới)

Rất nhiều bạn **hiểu bài khi đọc**, nhưng vào phỏng vấn lại bị khớp: nói vòng vo 3 phút không vào ý chính, hoặc chỉ trả lời được định nghĩa sách giáo khoa nên bị đánh giá là "học vẹt". Hãy luyện theo đúng quy trình **3 bước** sau:

### Quy trình 3 bước tự Mock tại nhà (Mỗi lượt 20–25 phút, chọn 1 Nhóm 5 câu)
1. **Bước 1 — Đóng `<details>` và NÓI THÀNH TIẾNG trong 30–45 giây:** Đừng đọc thầm trong đầu! Mở đồng hồ bấm giờ (hoặc ghi âm điện thoại), tập trình bày trọn vẹn như đang ngồi trước Tech Lead. Nghe lại 1 lần bạn sẽ phát hiện ngay chỗ mình còn ngập ngừng.
2. **Bước 2 — Mở `<details>` đối chiếu 3 tiêu chí:** Kiểm tra xem câu trả lời của mình đã đủ: *(a) Nói đúng bản chất chưa? (b) Có dùng đúng từ khóa chuyên môn chưa? (c) Có neo được vào 1 ví dụ thật trong `cinema-booking` chưa?*
3. **Bước 3 — Luyện đỡ câu Follow-up (🔥):** Tech Lead luôn hỏi xoáy thêm 1–2 tầng để kiểm tra độ sâu. Nếu câu nào bị "đứng hình", đánh dấu ⭐ để 48 giờ sau mở lại trả lời bằng lời của riêng mình.

### Công thức trả lời "30 Giây Ăn Điểm" (Direct → Why → Real Project)
- **10 giây đầu — Trả lời thẳng (Direct):** Chốt luôn kết luận (*"Dạ có / Không / Em chọn cách X"*).
- **10 giây giữa — Giải thích ngắn bản chất (Why):** Nêu đúng 1–2 từ khóa cốt lõi (*"Vì AOP Proxy...", "Vì Leftmost Prefix..."*).
- **10 giây cuối — Kéo về dự án thật (Real Project):** *"Trong dự án `cinema-booking`, ở bảng `outbox_event` / class `BookingExpiryService`, tụi em áp dụng cách này để..."*.

**So sánh sự khác biệt giữa 2 câu trả lời cho cùng câu hỏi *"Tại sao tắt OSIV?"*:**
- ❌ **Kiểu học vẹt (5/10):** *"Dạ OSIV là Open Session In View, trên mạng khuyên nên set thành false vì để true nó bị chậm hiệu năng với dính Lazy Loading ạ."* → Mơ hồ, bị hỏi vặn là gãy ngay.
- ✅ **Chuẩn 30 giây (10/10):** *"Em luôn tắt **`open-in-view: false`** trên Production. Vì khi để `true`, Spring giữ Hibernate Session và **chiếm luôn 1 DB Connection của HikariCP** xuyên suốt từ Controller đến lúc render xong JSON — nếu request gọi thêm API chậm hoặc bắn thêm Lazy SQL ở tầng Web sẽ nhanh chóng làm cạn Pool. Trong `cinema-booking`, em tắt OSIV, tải đủ dữ liệu bằng `JOIN FETCH`/DTO trong `@Service` rồi map sang `record` DTO trước khi rời Transaction."*

### Khi gặp câu KHÔNG BIẾT, xử lý sao để VẪN ghi điểm?
> ❌ **Tuyệt đối tránh:** Chém gió bịa đặt (Tech Lead phát hiện sau 3 giây và trừ sạch điểm trung thực) hoặc cụt lủn *"Em không biết ạ"* rồi im bặt.
>
> ✅ **Câu đỡ chuẩn ứng viên có tư duy kỹ sư:**
> *"Trường hợp cụ thể về **[X]** em chưa trực tiếp xử lý trên dự án nên chưa dám khẳng định 100%, nhưng dựa trên nguyên lý **[Y liên quan]** em đã làm thì em suy đoán cơ chế của nó là **[...]**. Nếu gặp ngoài thực tế, em sẽ kiểm chứng bằng cách **[chạy `EXPLAIN (ANALYZE, BUFFERS)` / bật SQL log / kiểm tra `pg_stat_activity`]**."*

---

## CHƯƠNG 3: Bộ 25 Câu Hỏi Phỏng Vấn Kinh Điển (5 Nhóm × 5 Câu)

> **Cách dùng:** Đọc câu hỏi → Tự trả lời to trong 30 giây → Bấm mở `<details>` để xem đáp án 3 tầng!

---

### NHÓM A: Flyway & Thiết Kế Schema (Câu 1 – 5)

#### Câu 1: Tại sao trên Production phải dùng Flyway kết hợp `spring.jpa.hibernate.ddl-auto: validate` mà cấm `update`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `ddl-auto: update` giống việc giao chìa khóa nhà cho thợ tự ý đập tường sửa phòng mỗi lần bạn mở cửa — không ghi nhật ký, không hoàn tác được, mà còn làm ẩu (đổi tên biến Java thành tạo thêm cột mới chứ không đổi tên cột cũ). Còn Flyway + `validate` giống việc mọi bản vẽ sửa nhà phải được đánh số thứ tự duyệt trước (`V1`, `V2`), xong xuôi thợ kiểm định (`validate`) mới đối chiếu xem nhà thật có khớp bản vẽ không.

2. 🎯 **Câu trả lời mẫu 30s:** *"Em tuyệt đối cấm `ddl-auto: update` trên Production vì Hibernate không kiểm soát được lịch sử thay đổi, không hỗ trợ rollback, không đổi tên/xóa cột an toàn, không tạo được Partial Index hay `CREATE INDEX CONCURRENTLY`, và dễ gây lock bảng khi nhiều pod cùng bật. Chuẩn trong `cinema-booking` là dùng **Flyway** quản lý mọi DDL qua file đánh phiên bản (`V1__init.sql`, `V2__seed.sql`) chạy trước, rồi cấu hình **`ddl-auto: validate`** để Hibernate kiểm tra `@Entity` khớp 100% với schema — sai lệch là fail-fast ngay lúc startup."*

3. 🔥 **Tech Lead hỏi vặn:** *"Sao không để `ddl-auto: none` cho app khởi động nhanh luôn, cần gì `validate`?"*
   - **Đỡ đòn:** *"`none` tắt hoàn toàn bước đối chiếu lúc startup, nên nếu Dev thêm field ở `@Entity` mà quên viết script Flyway hoặc sai kiểu dữ liệu, app vẫn sống bình thường rồi đợi tới lúc khách thật bấm mua vé mới nổ 500 trên Production. `validate` chỉ tốn vài trăm mili-giây nhưng chặn sạch lỗi lệch schema ngay từ vòng CI/Testcontainers."*

</details>

#### Câu 2: Flyway quản lý lịch sử bằng bảng nào? Nếu lỡ sửa file `V1__init.sql` đã chạy rồi thì chuyện gì xảy ra và xử lý thế nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mỗi khi Flyway chạy xong 1 file SQL, nó đóng dấu vân tay (**`checksum`**) của file đó vào sổ cái tên **`flyway_schema_history`**. Lần sau khởi động lại, Flyway quét lại vân tay file hiện tại — chỉ cần bạn lén thêm 1 dấu cách trong `V1`, vân tay lệch ngay lập tức và Flyway khóa cửa không cho app chạy để đảm bảo môi trường Dev, Staging và Production giống hệt nhau.

2. 🎯 **Câu trả lời mẫu 30s:** *"Flyway lưu vết vào bảng **`flyway_schema_history`** gồm `version`, `script`, **`checksum`** và `success`. Nếu ai đó sửa file `V1` đã được apply, app sẽ chết ngay khi khởi động với lỗi **`Validate failed: Migration checksum mismatch`**. Nguyên tắc bất di bất dịch là **migration đã deploy là bất biến (immutable)** — muốn sửa schema phải tạo file mới `V3__...sql`. Tuyệt đối không chạy `flyway repair` bừa trên Production (chỉ ở local dev mới reset DB sạch)."*

3. 🔥 **Tech Lead hỏi vặn:** *"Khi deploy Kubernetes có 3 pod `booking-service` khởi động cùng 1 giây, làm sao 3 pod không chạy đè `V3__...sql` lên nhau? Và nếu `V3` lỗi ở câu SQL thứ 3/5 thì trên PostgreSQL có bị nửa vời không?"*
   - **Đỡ đòn:** *"Flyway tự dùng **database lock** (PostgreSQL Advisory Lock / khóa `flyway_schema_history`): Pod 1 lấy khóa chạy `V3`, Pod 2 và 3 đứng chờ rồi thấy `V3` đã xong nên bỏ qua. Ngoài ra nhờ PostgreSQL hỗ trợ **Transactional DDL**, toàn bộ 5 câu lệnh trong `V3` được bọc trong 1 transaction nên lỗi ở câu 3 sẽ rollback sạch câu 1 và 2 (khác với MySQL bị implicit commit từng lệnh DDL)."*

</details>

#### Câu 3: Cần đổi tên một cột trên bảng có traffic liên tục trong Kubernetes Rolling Update mà KHÔNG được downtime. Bạn làm thế nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Khi Kubernetes cập nhật cuốn chiếu (Rolling Update), trong vài phút sẽ có **Pod code cũ và Pod code mới chạy song song** trên cùng 1 DB. Nếu chạy ngay `ALTER TABLE ... RENAME COLUMN`, toàn bộ Pod cũ đang hỏi tên cột cũ sẽ chết hàng loạt! Giải pháp là **bắc cầu 2 làn (Expand-and-Contract)**: mở thêm làn mới trước, đi song song 2 làn tới khi xe cũ rút hết mới phá làn cũ.

2. 🎯 **Câu trả lời mẫu 30s:** *"Em áp dụng mẫu **Expand-and-Contract (Parallel Change)** gồm 4 bước qua nhiều bản deploy nối tiếp:"*
   ```text
   Bước 1 (Expand)     : Flyway ADD COLUMN new_col NULLABLE (không đụng old_col).
   Bước 2 (Dual-Write) : Deploy code ghi cả 2 cột, đọc COALESCE(new_col, old_col) + backfill batch nhỏ.
   Bước 3 (Switch Read): Khi backfill 100% & mọi pod lên mới -> chỉ đọc/ghi new_col.
   Bước 4 (Contract)   : Ổn định sau 1-2 release -> Flyway DROP COLUMN old_col.
   ```

3. 🔥 **Tech Lead hỏi vặn:** *"Trong Bước 2, nếu backfill 10 triệu dòng mà bạn chạy 1 lệnh `UPDATE booking SET new_col = old_col;` cho nhanh thì hậu quả gì xảy ra?"*
   - **Đỡ đòn:** *"Lệnh `UPDATE` đơn lẻ 10 triệu dòng sẽ khóa hàng triệu bản ghi, sinh 10 triệu **dead tuples** làm phình bảng/WAL và làm nghẽn toàn bộ traffic thật! Phải viết script backfill theo **từng batch nhỏ 1.000–5.000 dòng** (lặp theo khóa chính/cursor) và nghỉ vài chục mili-giây giữa các batch để `autovacuum` kịp dọn."*

</details>

#### Câu 4: Khi nào chọn khóa chính `BIGSERIAL`, khi nào chọn `UUID`? Giải thích bằng chính schema của `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `BIGSERIAL` giống số thứ tự bốc ở ngân hàng (`1, 2, 3...`): nhỏ gọn 8 byte, xếp nối đuôi nhau rất gọn trên cây B-Tree nên ghi và tìm nhanh, nhưng nhìn URL `/bookings/1050` là lộ ngay doanh số và kẻ xấu dễ thử `1049`. Còn `UUID` giống mã số ngẫu nhiên 128-bit: không ai đoán được, app tự sinh trước khi gọi DB cũng không sợ trùng, nhưng nặng gấp đôi (16 byte) và nếu dùng UUIDv4 ngẫu nhiên hoàn toàn sẽ dễ làm phân mảnh B-Tree.

2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `cinema-booking`, em phân nhóm rõ ràng: các bảng danh mục đọc nhiều như `movie`, `cinema`, `hall`, `seat`, `showtime` dùng **`BIGSERIAL`** (8 byte, tăng tuần tự, tối ưu dung lượng Index và FK); còn các bảng giao dịch & sự kiện phân tán như `booking`, `payment`, `outbox_event` dùng **`UUID`** để chống lộ sản lượng/IDOR và cho phép tầng Java sinh `bookingId` trước khi lưu DB (dùng làm chủ sở hữu khóa ghế trên Redis và partition key trên Kafka)."*

3. 🔥 **Tech Lead hỏi vặn:** *"Dùng UUIDv4 làm PK trên bảng `booking` chục triệu dòng có điểm yếu hiệu năng gì? Khắc phục thế nào? Và tiện hỏi luôn: nếu xóa dòng `SELECT setval(...)` ở cuối file `V2__seed.sql` của `movie-service` thì có lỗi gì?"*
   - **Đỡ đòn:** *"UUIDv4 ngẫu nhiên gây **B-Tree page split (phân mảnh trang đĩa)** khi `INSERT` lượng lớn — giải pháp hiện đại là dùng **UUIDv7** (gắn timestamp ở đầu nên tăng gần như tuần tự). Còn nếu xóa `SELECT setval(...)` sau khi `INSERT` cứng `id = 1..10` trong `V2__seed.sql`, sequence của `BIGSERIAL` vẫn đứng ở `1` → ngay khi Admin tạo phim mới sẽ nổ lỗi **`duplicate key value violates unique constraint`**!"*

</details>

#### Câu 5: Vì sao giá vé bắt buộc dùng `NUMERIC`/`BigDecimal` (cấm `double`), và mốc thời gian bắt buộc dùng `TIMESTAMPTZ`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `double`/`float` lưu số theo hệ nhị phân nên ngay phép cộng đơn giản `0.1 + 0.2` cũng ra `0.30000000000000004` — tính tổng tiền vé hay chiết khấu mà lệch số lẻ là sai sổ sách kế toán ngay! Còn `TIMESTAMP` không có múi giờ giống câu ghi chú *"Phim chiếu lúc 20:00"* mà chẳng biết giờ Hà Nội hay giờ London — đổi server sang AWS Singapore một phát là cả rạp lệch 7 tiếng.

2. 🎯 **Câu trả lời mẫu 30s:** *"Với tiền tệ, em luôn dùng **`NUMERIC`** trong PostgreSQL (`NUMERIC(12, 0)` cho `showtime.base_price`, `NUMERIC(15, 2)` cho `booking.total_amount`) ánh xạ sang **`BigDecimal`** trong Java, kèm quy chuẩn làm tròn rõ ràng như `setScale(0, RoundingMode.HALF_UP)` khi tính giá ghế `STANDARD`/`VIP`/`COUPLE` trong `cinema-service`. Với mọi mốc thời gian (`start_time`, `expires_at`, `created_at`), em dùng **`TIMESTAMPTZ`** ánh xạ sang Java `Instant` (luôn chuẩn hóa UTC), chỉ quy đổi sang `ZoneId.of("Asia/Ho_Chi_Minh")` khi lọc theo ngày ở tầng ứng dụng."*

3. 🔥 **Tech Lead hỏi vặn:** *"Hai cái bẫy kinh điển khi code Java với `BigDecimal` là gì?"*
   - **Đỡ đòn:** *"(1) **So sánh bằng `.equals()`**: `new BigDecimal("100.0").equals(new BigDecimal("100.00"))` trả về **`false`** vì khác `scale` → luôn dùng **`.compareTo() == 0`**; (2) **Truyền `double` vào constructor**: `new BigDecimal(0.1)` vẫn dính sai số nhị phân → luôn dùng `BigDecimal.valueOf(0.1)` hoặc `new BigDecimal("0.1")`."*

</details>

---

### NHÓM B: JPA / Hibernate & REST / Validation (Câu 6 – 10)

#### Câu 6: Persistence Context & Dirty Checking hoạt động ra sao? `flush()` khác `commit()` ở điểm nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** **Persistence Context** (First-Level Cache) là cái bàn làm việc riêng của 1 Transaction. Khi bạn lấy 1 hồ sơ (`Entity`) từ tủ (DB) đặt lên bàn (trạng thái `Managed`), Hibernate tự chụp sẵn 1 bản photocopy gốc (snapshot). Tới lúc kết thúc, nó so bản bạn vừa sửa với bản photocopy (**Dirty Checking**) — thấy chỗ nào đổi là tự động bắn câu `UPDATE` xuống DB mà không cần gọi `save()`. Còn `flush()` chỉ là đẩy câu SQL xuống DB tạm giữ trong giao dịch, còn `commit()` mới là ký duyệt chốt vĩnh viễn!

2. 🎯 **Câu trả lời mẫu 30s:** *"Persistence Context quản lý vòng đời 4 trạng thái Entity (`Transient`, `Managed`, `Detached`, `Removed`) trong phạm vi 1 Transaction. Với Entity đang `Managed`, gọi `booking.expire(now)` là đủ để Hibernate tự sinh `UPDATE` nhờ **Dirty Checking** khi flush. Khác biệt cốt lõi: **`flush()`** chỉ đồng bộ SQL từ bộ nhớ xuống DB (vẫn rollback được và TX khác chưa thấy), còn **`commit()`** mới chốt dữ liệu bền vững — ví dụ trong `BookingExpiryService`, tụi em gọi `saveAndFlush()` để ép DB kiểm tra `@Version` ngay lập tức trước khi ghi outbox."*

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu viết batch job load 50.000 Entity bằng JPA để cập nhật trong cùng 1 `@Transactional`, Persistence Context sẽ gây ra sự cố gì?"*
   - **Đỡ đòn:** *"Toàn bộ 50.000 Entity + 50.000 bản snapshot gốc bị giữ chặt trong Heap suốt Transaction, dẫn tới **`OutOfMemoryError`** và làm Dirty Checking quét siêu chậm. Cách xử lý là chia batch 500 dòng gọi `entityManager.flush()` + `entityManager.clear()`, hoặc dùng JPQL bulk update / `JdbcTemplate`."*

</details>

#### Câu 7: Hibernate Proxy hoạt động thế nào và tại sao CẤM gắn `@Data` của Lombok lên JPA `@Entity`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Với quan hệ `@ManyToOne(fetch = LAZY)` (như `Showtime → Hall`), Hibernate không đi lấy luôn `Hall` mà nhét vào đó một **"hình nộm" (Proxy)** do ByteBuddy tạo ra chỉ biết mỗi `hall_id`. Chỉ khi nào bạn gọi `hall.getName()`, hình nộm mới chạy xuống DB lấy dữ liệu thật. Nếu gắn `@Data` của Lombok, nó tự sinh `toString()` và `equals()` chạm vào TẤT CẢ các field — vô tình chọc nổ mọi hình nộm gây bắn SQL loạn xạ hoặc chết `LazyInitializationException`!

2. 🎯 **Câu trả lời mẫu 30s:** *"Hibernate tạo subclass Proxy bằng **ByteBuddy** ở runtime để hỗ trợ `FetchType.LAZY`. Em không bao giờ gắn `@Data` lên `@Entity` vì 3 lý do: (1) `@ToString` mặc định chạm vào field `LAZY` gây bắn query thừa hoặc nổ `LazyInitializationException` khi log; (2) `@EqualsAndHashCode` dùng toàn bộ field làm đổi `hashCode()` sau khi Entity nhận `id` từ DB (mất phần tử trong `HashSet`) hoặc gây `StackOverflowError` với quan hệ 2 chiều; (3) sinh setter bừa bãi cho cả `id`/`version`. Ngoài ra trong `Movie.java`, khi dùng `@Builder` cho field có khởi tạo sẵn như `List<String> genres = new ArrayList<>()`, bắt buộc phải kèm **`@Builder.Default`** nếu không field sẽ bị `null`!"*

3. 🔥 **Tech Lead hỏi vặn:** *"Mặc định `FetchType` của `@ManyToOne`, `@OneToOne`, `@OneToMany`, `@ManyToMany` trong JPA là gì? Cái nào nguy hiểm nhất?"*
   - **Đỡ đòn:** *"`@ManyToOne` và `@OneToOne` mặc định là **`EAGER`** (rất nguy hiểm vì kéo theo bảng liên quan không cần thiết và dễ gây N+1 khi chạy JPQL); còn `@OneToMany` và `@ManyToMany` mặc định là **`LAZY`**. Quy tắc chuẩn là **ép tất cả về `LAZY`** rồi chủ động fetch theo từng use case."*

</details>

#### Câu 8: Lỗi N+1 Query là gì? Nêu 4 vũ khí diệt N+1 và 2 cái bẫy chết người của `JOIN FETCH`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Bạn cần hiển thị 50 suất chiếu kèm tên phòng chiếu. Thay vì đi siêu thị 1 chuyến lấy đủ cả hai, Hibernate đi 1 chuyến lấy 50 suất chiếu (`1` query), rồi với MỖI suất chiếu lại chạy ra siêu thị hỏi tên phòng thêm 1 lần (`50` query) → tổng **51 chuyến (`N + 1`)**! Khi có 100 người cùng xem lịch chiếu, DB ngập trong 5.100 câu SQL nhỏ li ti.

2. 🎯 **Câu trả lời mẫu 30s:** *"N+1 xảy ra khi 1 query lấy N bản ghi cha rồi vòng lặp truy cập quan hệ `LAZY` (hoặc `EAGER` với JPQL) bắn thêm N query con. Có **4 cách xử lý**: (1) **`JOIN FETCH`** trong JPQL (như `ShowtimeRepository.findByIdWithHallAndCinema` ở `cinema-service`); (2) **`@EntityGraph`**; (3) **`@BatchSize(size = 50)`** gom N query thành `WHERE movie_id IN (?, ?, ...)` (như `Movie.genres` ở `movie-service`); (4) **DTO Projection** chỉ lấy đúng cột cần. Hai cái bẫy lớn của `JOIN FETCH`:"*
   - **`MultipleBagFetchException`:** `JOIN FETCH` cùng lúc từ **2 collection kiểu `List` (`@OneToMany`)** trở lên sẽ nổ lỗi ngay lúc chạy (do tích Đề-các phình dòng).
   - **Cảnh báo `HHH90003004`:** Dùng **`JOIN FETCH` trên quan hệ 1-N kết hợp `Pageable`** → Hibernate bỏ `LIMIT/OFFSET` ở SQL, **kéo toàn bộ bảng lên RAM** để tự cắt trang → có thể gây OOM!

3. 🔥 **Tech Lead hỏi vặn:** *"Vậy làm sao vừa phân trang `Page<Booking>` chuẩn trên DB, vừa lấy danh sách `BookingSeat` con mà không bị N+1 lẫn `HHH90003004`?"*
   - **Đỡ đòn:** *"Em tách thành **2 query gọn nhẹ**: Query 1 phân trang chỉ lấy danh sách **`List<UUID> ids`** của trang hiện tại (có `LIMIT/OFFSET` thật ở SQL); Query 2 dùng `JOIN FETCH b.seats WHERE b.id IN (:ids)` — hoặc cấu hình `@BatchSize(size = 20)` trên `Booking.seats`. Tổng chỉ tốn đúng **2 câu SQL**, không bao giờ tràn RAM!"*

</details>

#### Câu 9: `spring.jpa.open-in-view` (OSIV) là gì? Tại sao Spring Boot mặc định bật `true` nhưng Production bắt buộc tắt `false`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mặc định Spring Boot bật `open-in-view: true` để người mới đỡ gặp lỗi `LazyInitializationException`: nó giữ nguyên Hibernate Session (và **mượn luôn 1 DB Connection từ HikariCP**) từ đầu Controller cho tới khi serialize xong toàn bộ JSON trả về client. Khổ nỗi nếu Controller gọi thêm dịch vụ ngoài chậm 2 giây hoặc khách mạng yếu, kết nối DB quý giá vẫn bị giữ khư khư chẳng làm gì!

2. 🎯 **Câu trả lời mẫu 30s:** *"OSIV kéo dài vòng đời Persistence Context ra tận tầng Web/View. Bật `true` gây 2 tai họa lớn trên Production: **giữ kẹt HikariCP Connection quá lâu** (dễ gây cạn Pool dưới tải cao) và **ẩn giấu N+1 Query** âm thầm chạy lúc Jackson serialize JSON. Trong toàn bộ service của `cinema-booking`, em cấu hình **`spring.jpa.open-in-view: false`**, tải trọn dữ liệu trong `@Service` và map sang **`record` DTO (`MovieDto`, `ShowtimeDto`)** trước khi rời Transaction — tuyệt đối không trả thẳng `@Entity` ra `@RestController`."*

3. 🔥 **Tech Lead hỏi vặn:** *"Ngoài chuyện tránh `LazyInitializationException` khi tắt OSIV, còn lý do nào khác khiến ta cấm trả thẳng `@Entity` từ `@RestController`?"*
   - **Đỡ đòn:** *"Còn 3 rủi ro lớn: (1) **Rò rỉ dữ liệu nhạy cảm** (trường nội bộ, mật khẩu, version); (2) **Vòng lặp JSON vô hạn (`StackOverflowError`)** với quan hệ 2 chiều `Hall ↔ Seat`; (3) **Vỡ API Contract** — đổi tên 1 cột DB làm Frontend hỏng theo. Ngoài ra trả `@Entity` còn dễ dính lỗ hổng Mass Assignment nếu nhận `@Entity` làm `@RequestBody`."*

</details>

#### Câu 10: Phân biệt `@NotNull`, `@NotEmpty`, `@NotBlank` và giải thích ý nghĩa `PageSerializationMode.VIA_DTO` ở Spring Boot 3.3+?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Ba annotation validate giống 3 lớp bảo vệ nghiêm ngặt tăng dần: `@NotNull` chỉ chặn "trống không" (`null`); `@NotEmpty` chặn thêm "hộp rỗng" (`""`, `[]`); còn **`@NotBlank`** (chỉ cho `String`) gắt nhất — chặn luôn chuỗi chỉ toàn dấu cách `"   "`. Còn **`VIA_DTO`** đóng gói kết quả phân trang vào khuôn JSON tiêu chuẩn gọn gàng, thay vì bê thẳng cấu trúc nội bộ `PageImpl` rườm rà ra API.

2. 🎯 **Câu trả lời mẫu 30s:** *"`@NotNull` chỉ kiểm tra `!= null` (dùng cho số, `BigDecimal`, ngày); `@NotEmpty` kiểm tra `!= null` và `size/length > 0` (dùng cho `List`, `Set`, `Map`); **`@NotBlank`** dùng cho `String`, kiểm tra `trim().length() > 0`. Trong `MovieRequest` của `movie-service`, em còn áp dụng **Container Element Validation** `List<@NotBlank String> genres` để chặn từng phần tử trắng trong mảng. Về phân trang, từ Spring Boot 3.3+ Spring cảnh báo khi trả thẳng `Page<T>` vì cấu trúc JSON của `PageImpl` không cam kết ổn định — nên trong `WebConfig.java`, em cấu hình `@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)` để tự bọc qua `PagedModel`, chỉ xuất `content` và `page` cực sạch."*

3. 🔥 **Tech Lead hỏi vặn:** *"`@Valid` (Jakarta) khác `@Validated` (Spring) ở đâu? Và với Enum trong `@Entity` như `Movie.status`, tại sao phải ghi rõ `@Enumerated(EnumType.STRING)`?"*
   - **Đỡ đòn:** *"`@Valid` dùng để kích hoạt validate đệ quy object lồng nhau trong `@RequestBody`, còn `@Validated` của Spring hỗ trợ **Validation Groups** (VD `OnCreate` vs `OnUpdate`) và gắn lên cấp class để validate `@RequestParam`/`@PathVariable` hoặc method `@Service`. Còn `@Enumerated` mặc định là **`ORDINAL`** (lưu số `0, 1, 2`) — chỉ cần ai đó chèn thêm 1 giá trị Enum vào giữa là toàn bộ dữ liệu cũ trong DB bị lệch nghĩa nghiêm trọng, nên bắt buộc dùng **`EnumType.STRING`**!"*

</details>

---

### NHÓM C: `@Transactional` Chuyên Sâu (Câu 11 – 15)

#### Câu 11: `@Transactional` hoạt động dưới nắp capo ra sao? Giải thích lỗi Self-Invocation (`this.method()`) và cách khắc phục!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `@Transactional` hoạt động nhờ **"anh bảo vệ đứng ở cổng" (Spring AOP Proxy)** bọc ngoài Bean của bạn. Ai từ Bean khác gọi vào cổng `A()`, anh bảo vệ chặn lại mở Transaction trước rồi mới cho vào. Nhưng nếu bên trong `A()`, bạn tự gọi `this.B()` — tức đi cửa sau trong nhà — thì **không hề đi qua cổng bảo vệ**, nên `@Transactional` gắn trên `B()` hoàn toàn vô hình!

2. 🎯 **Câu trả lời mẫu 30s:** *"Spring bọc Bean có `@Transactional` bằng **AOP Proxy** (mặc định CGLIB subclass trong Spring Boot), sử dụng `TransactionInterceptor` + `PlatformTransactionManager` để mở/commit/rollback TX và lưu tài nguyên vào **`ThreadLocal`** (`TransactionSynchronizationManager`). Do đó **4 trường hợp `@Transactional` bị vô hiệu**: (1) **Self-Invocation (`this.method()`)**; (2) Gắn trên hàm `private`/`final`/`static`; (3) Nhảy sang Thread khác (`@Async`/`CompletableFuture`) vì mất `ThreadLocal`; (4) Chưa được Spring quản lý (`new Service()`). Cách sửa sạch nhất là **tách sang Bean riêng** (như `BookingSagaService` gọi `BookingSagaTxService` trong `cinema-booking`) hoặc dùng `TransactionTemplate`."*
   ```java
   // ❌ Self-Invocation: this.saveOrder() bỏ qua Proxy -> KHÔNG mở Transaction!
   public void process() { this.saveOrder(); }
   @Transactional public void saveOrder() { ... }
   ```

3. 🔥 **Tech Lead hỏi vặn:** *"Tại sao không tự `@Autowired @Lazy` chính Bean đó vào class cho gọn thay vì tách thành 2 Service?"*
   - **Đỡ đòn:** *"Tự inject tạo circular dependency và là code smell che giấu việc một class đang ôm quá nhiều trách nhiệm (vừa điều phối/retry vừa xử lý ranh giới DB). Tách hẳn `BookingSagaTxService` chuyên Transaction giúp code sạch, tách biệt retry/network call khỏi `@Transactional` và viết Unit Test cực dễ."*

</details>

#### Câu 12: Khi nào `@Transactional` TỰ ĐỘNG rollback, khi nào KHÔNG rollback? Bẫy `try/catch` nuốt lỗi là gì?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mặc định Spring chỉ cuống cuồng hủy giao dịch (rollback) khi gặp sự cố bất ngờ (`RuntimeException` và `Error`). Còn lỗi đã khai báo sẵn (`Checked Exception` như `IOException`, `SQLException`) thì Spring nghĩ *"chắc lập trình viên có chủ đích xử lý"* nên nó... **vẫn COMMIT dữ liệu**! Tương tự, nếu bạn dùng `try/catch` bắt lỗi bên trong hàm mà quên ném lại, anh bảo vệ Proxy ngoài cổng thấy hàm kết thúc êm đẹp nên cũng **COMMIT luôn**!

2. 🎯 **Câu trả lời mẫu 30s:** *"Mặc định Spring `@Transactional` chỉ tự rollback với **Unchecked Exception** (`RuntimeException`, `Error`) và **KHÔNG rollback với Checked Exception** (`Exception`). Vì vậy nếu hàm có thể ném Checked Exception mà vẫn cần hủy DB, bắt buộc khai báo **`@Transactional(rollbackFor = Exception.class)`**. Ngoài ra, nếu dùng `try/catch` trong hàm để ghi log hoặc chuyển đổi ngoại lệ, bắt buộc phải **re-throw** hoặc gọi `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()` để tránh nuốt lỗi làm commit dữ liệu hỏng."*

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu trong `@Transactional` em gọi `repo.saveAndFlush(booking)` ở dòng 1 rồi dòng 5 gặp `RuntimeException`, dữ liệu dòng 1 đã bị ghi chết vào DB chưa?"*
   - **Đỡ đòn:** *"Chưa ạ! `saveAndFlush()` chỉ gửi câu `INSERT/UPDATE` xuống phiên làm việc hiện tại của PostgreSQL chứ chưa `COMMIT`. Khi `RuntimeException` thoát ra ngoài AOP Proxy, Spring gửi lệnh `ROLLBACK` trên connection đó → toàn bộ thay đổi ở dòng 1 bị hủy sạch."*

</details>

#### Câu 13: `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only` xảy ra khi nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hàm cha `A` mở 1 giao dịch chung rồi gọi hàm con `B` (cùng dùng `REQUIRED` → dùng chung 1 phiếu giao dịch). Hàm con `B` nổ `RuntimeException` → anh bảo vệ Proxy của `B` lặng lẽ đóng con dấu đỏ **"HỦY GIAO DỊCH (`rollback-only`)"** lên tờ phiếu chung. Hàm cha `A` lại dùng `try/catch` nuốt lỗi của `B` rồi hí hửng chạy tới cuối hàm đòi `COMMIT`. Lúc chốt sổ, Proxy của `A` thấy con dấu đỏ bèn ném ngay **`UnexpectedRollbackException`**!

2. 🎯 **Câu trả lời mẫu 30s:** *"Lỗi này xảy ra khi 2 Bean cùng tham gia 1 Physical Transaction qua **`Propagation.REQUIRED`**: Bean con ném `RuntimeException` nên `TransactionInterceptor` đánh dấu giao dịch chung là **`rollback-only`**, nhưng Bean cha lại `try/catch` nuốt lỗi và cố hoàn tất bình thường. Tới lúc Bean cha gọi `commit()`, Spring phát hiện cờ `rollback-only` nên hủy toàn bộ cả cha lẫn con và ném `UnexpectedRollbackException`."*
   ```text
   BeanA.outer() [Mở TX1] ──▶ BeanB.inner() [Chung TX1] ──▶ Ném RuntimeException (đánh dấu TX1 = rollback-only!)
        ▲                                                          │
        └──────── try/catch nuốt lỗi, chạy tiếp tới commit() ──────┘ ──▶ 💥 UnexpectedRollbackException!
   ```

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu hàm con chỉ làm việc phụ (VD ghi log audit lỗi) và bạn thật sự muốn lỗi của con KHÔNG làm hủy giao dịch của cha, bạn xử lý thế nào?"*
   - **Đỡ đòn:** *"Có 3 cách chuẩn: (1) Đẩy việc phụ sang chạy bất đồng bộ / **`AFTER_COMMIT`** hoặc Outbox; (2) Chạy hàm con trong **`Propagation.REQUIRES_NEW`** (hoặc `NESTED` dùng PostgreSQL Savepoint nếu cần giữ trong cùng TX) để lỗi con chỉ rollback riêng phần con; (3) Nếu hàm con không sửa DB, đánh dấu `noRollbackFor` cho loại exception nghiệp vụ đó."*

</details>

#### Câu 14: `Propagation.REQUIRES_NEW` hoạt động ra sao và tại sao nó có thể gây **HikariCP Connection Pool Deadlock** làm sập hệ thống?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Tưởng tượng quán ăn chỉ có **10 cái bàn** (`maximum-pool-size = 10`). Đúng lúc 10 vị khách (10 thread) đang ngồi chiếm đủ cả 10 bàn (`TX cha`), cả 10 người đồng loạt đòi: *"Cho tôi thêm 1 bàn mới riêng (`REQUIRES_NEW`), tôi ăn xong món phụ mới đứng dậy trả bàn cũ!"*. Quán hết sạch bàn trống, không ai chịu trả bàn cũ → cả 10 người ngồi đợi nhau đúng 30 giây rồi sập toàn bộ quán!

2. 🎯 **Câu trả lời mẫu 30s:** *"`REQUIRES_NEW` **tạm treo (suspend)** Transaction cha hiện tại và mượn một **DB Connection + Physical Transaction hoàn toàn mới** để commit/rollback độc lập (như `JdbcIdempotencyStore` trong `payment-service` dùng `TransactionTemplate` với `PROPAGATION_REQUIRES_NEW` để đặt chỗ/xóa `idempotency_key` ngay lập tức). Rủi ro chết người là **HikariCP Pool Starvation/Deadlock**: mỗi luồng lồng nhau giữ đồng thời **2 Connection** — khi số request đồng thời chạm `maximum-pool-size`, toàn bộ pool bị TX cha giữ hết và đồng loạt chờ Connection thứ 2 cho `REQUIRES_NEW` cho tới khi nổ `Connection is not available, request timed out after 30000ms`."*

3. 🔥 **Tech Lead hỏi vặn:** *"Làm sao thiết kế để tránh hoàn toàn bẫy Pool Deadlock này mà vẫn đảm bảo hành vi độc lập?"*
   - **Đỡ đòn:** *"Nguyên tắc vàng là **không lồng `REQUIRES_NEW` bên trong TX cha** — hãy gọi tuần tự 2 giao dịch tách rời nhau từ một lớp điều phối không có `@Transactional` (như `IdempotencyService` gọi `tryReserve()` commit xong rồi mới mở TX thanh toán chính). Nếu bất đắc dĩ phải lồng, cần kiểm soát kích thước pool đủ lớn so với concurrency (`poolSize > maxThreads × depth`) hoặc dùng DataSource riêng."*

</details>

#### Câu 15: Vì sao cấm gọi mạng (HTTP/gRPC/Redis/Elasticsearch) bên trong `@Transactional`, và cách dùng `AFTER_COMMIT` đúng chuẩn?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Đang mở `@Transactional` nghĩa là bạn đang **cầm chìa khóa 1 DB Connection và khóa các dòng vừa sửa**. Nếu trong lúc đó bạn gọi sang API ngoài mất 3 giây, Connection DB ngồi chờ vô ích 3 giây (chỉ cần 10 khách là hết sạch Pool!). Nguy hiểm hơn, nếu bạn nhả ghế Redis hoặc bắn WebSocket báo *"Ghế trống"* trước khi DB commit, lỡ dòng cuối DB bị rollback thì **Redis báo trống còn DB lại ghi đã bán**!

2. 🎯 **Câu trả lời mẫu 30s:** *"Giữ `@Transactional` qua network call gây 2 hậu quả: **cạn kiệt HikariCP Pool** và **lệch dữ liệu giữa DB với hệ thống ngoài** khi TX rollback. Chuẩn trong `cinema-booking` là giữ Transaction siêu ngắn chỉ bọc thao tác DB, còn side-effect (nhả ghế Redis, đẩy WebSocket, sync Elasticsearch) được đăng ký chạy sau commit bằng **`TransactionSynchronizationManager.registerSynchronization(... afterCommit)`** (ở `BookingExpiryService`) hoặc **`@TransactionalEventListener(phase = AFTER_COMMIT)`** (ở `MovieIndexSyncListener`). Với sự kiện nghiệp vụ không được phép mất (Kafka), em dùng **Transactional Outbox**."*

3. 🔥 **Tech Lead hỏi vặn:** *"Bạn có tự soi ra chỗ nào ngay trong `movie-service` hoặc `cinema-service` hiện tại đang vi phạm quy tắc này không?"*
   - **Đỡ đòn:** *"Dạ có — đây chính là 2 phát hiện khi em review sâu code dự án: (1) Ở `MovieService`, `search()` đang gắn `@Transactional(readOnly = true)` bọc ngoài lời gọi Elasticsearch, và `cacheService.evictMovieAndLists()` đang gọi trước khi TX commit; (2) Ở `ShowtimeService.create()`, lời gọi Feign `movieCatalogGateway.getMovieOrThrow()` đang nằm trong `@Transactional`. Cách refactor chuẩn là gọi mạng trước khi mở TX (dùng `TransactionTemplate` hoặc tách service) và đẩy cache evict sang `AFTER_COMMIT`."* *(Cực kỳ ghi điểm tư duy Senior!)*

</details>

---

### NHÓM D: PostgreSQL Index & `EXPLAIN ANALYZE` (Câu 16 – 20)

#### Câu 16: B-Tree Index và quy tắc **Leftmost Prefix** hoạt động thế nào? Đặt thứ tự cột trong Composite Index sao cho chuẩn?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hãy hình dung cuốn **danh bạ điện thoại** sắp xếp theo **`(Họ, Tên)`**. Tìm *"Nguyễn An"* (có cả Họ + Tên) hay tất cả người họ *"Nguyễn"* (chỉ có Họ) đều tra siêu nhanh! Nhưng nếu chỉ biết tên *"An"* mà không biết Họ thì đành lật từng trang từ đầu tới cuối — đó chính là quy tắc **Leftmost Prefix (tiền tố ngoài cùng bên trái)**.

2. 🎯 **Câu trả lời mẫu 30s:** *"B-Tree Index giữ khóa có thứ tự nên tối ưu `O(log n)` cho `=`, `<`, `>`, `BETWEEN`, `ORDER BY` và `LIKE 'abc%'`. Với Composite Index `(A, B, C)`, PostgreSQL chỉ tận dụng tốt từ cột trái sang phải:"*

   | Điều kiện `WHERE` | Index `(movie_id, start_time)` có dùng được không? |
   |---|---|
   | `movie_id = 1 AND start_time >= ...` | ✅ Ăn trọn cả 2 cột |
   | `movie_id = 1` | ✅ Ăn cột trái `movie_id` |
   | `start_time >= ...` *(thiếu `movie_id`)* | ❌ Vi phạm Leftmost Prefix → phải tạo riêng `idx_showtime_start_time`! |

   *"Quy tắc chọn thứ tự cột chuẩn là: **cột so sánh bằng (`=`) đặt trước, cột so sánh khoảng (`>`/`<`/`BETWEEN`) hoặc `ORDER BY` đặt sau** (như `idx_booking_user_created ON booking (user_id, created_at DESC)`)."*

3. 🔥 **Tech Lead hỏi vặn:** *"Trong `booking-service/V1__init.sql`, bảng `sold_seat` có `UNIQUE (showtime_id, seat_code)` VÀ thêm `CREATE INDEX idx_sold_seat_showtime ON sold_seat (showtime_id)`. Có vấn đề gì ở đây?"*
   - **Đỡ đòn:** *"Đó là **Redundant Index (Index dư thừa)** ạ! Ràng buộc `UNIQUE (showtime_id, seat_code)` đã tự tạo B-Tree Index có `showtime_id` đứng đầu (Leftmost Prefix) nên phục vụ sẵn mọi truy vấn `WHERE showtime_id = ?` (tương tự `idx_booking_seat_booking_id` cũng trùng với `uq_booking_seat_booking_code`). Xóa bớt Index thừa giúp giảm dung lượng đĩa và tăng tốc độ `INSERT`."*

</details>

#### Câu 17: Phân biệt **Partial Index**, **Covering Index** và **Expression Index** — lấy ví dụ thực tế trong `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Partial Index:** Thư viện 10 triệu cuốn nhưng chỉ lập mục lục cho đúng **50 cuốn mới nhập chưa phân loại** → mục lục bé tí nằm gọn trong RAM!
   - **Covering Index:** Mục lục ghi luôn cả tiêu đề + giá + số trang → đọc xong ngay tại mục lục (**`Index Only Scan`**) khỏi cần đi vào kệ lấy sách thật.
   - **Expression Index:** Lập mục lục sẵn theo dạng chữ thường `LOWER(title)` để tìm không phân biệt hoa thường vẫn dùng được B-Tree.

2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `cinema-booking`, em dùng **Partial Index** ở 2 bảng nóng nhất: `idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL` và `idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING'` — giữ kích thước Index siêu nhỏ dù bảng chứa hàng chục triệu dòng lịch sử đã xong. **Covering Index** (`CREATE INDEX ... INCLUDE (col)`) nhúng thêm cột phụ để câu `SELECT` đạt **`Index Only Scan`** không đụng Heap. Còn **Expression Index** (`ON movie (LOWER(title))`) giải cứu các câu query bắt buộc biến đổi hàm ở `WHERE`."*

3. 🔥 **Tech Lead hỏi vặn:** *"Tại sao ngay cả khi đã tạo Covering Index đạt `Index Only Scan`, dòng `Heap Fetches` trong `EXPLAIN ANALYZE` đôi khi vẫn rất cao?"*
   - **Đỡ đòn:** *"Vì PostgreSQL không lưu thông tin MVCC (`xmin`/`xmax`) bên trong Index! Để chắc chắn dòng đó hiển thị với snapshot hiện tại, Postgres phải tra **Visibility Map (VM)** — chỉ các trang đã được `VACUUM` đánh dấu `all-visible` mới bỏ qua được bảng chính. Nếu `autovacuum` tụt hậu, `Heap Fetches` tăng vọt làm `Index Only Scan` chậm đi rõ rệt."*

</details>

#### Câu 18: Kể 6 nguyên nhân phổ biến làm mất tác dụng Index trên PostgreSQL, và câu bẫy: Foreign Key có tự động có Index không?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Có Index rồi nhưng viết SQL bất cẩn thì PostgreSQL vẫn "ngó lơ"! Chỉ cần bạn bọc hàm quanh cột (`LOWER()`, `DATE()`), đặt dấu `%` ở đầu `LIKE '%phim%'`, hoặc câu lệnh lấy ra quá nhiều dòng (>20–30% bảng), Planner sẽ quyết định đọc thẳng từ đầu tới cuối bảng (`Seq Scan`) còn nhanh hơn. Đặc biệt, khác với MySQL InnoDB, PostgreSQL **KHÔNG tự tạo Index cho Foreign Key**!

2. 🎯 **Câu trả lời mẫu 30s:** *"6 lý do hàng đầu làm mất Index là: **(1) Bọc hàm quanh cột có Index** (như `DATE(start_time)` hay `LOWER(title)` trong `MovieRepository.withFilters`); **(2) `LIKE '%keyword%'`** có wildcard ở đầu (phải dùng Elasticsearch hoặc GIN `pg_trgm`); **(3) Vi phạm Leftmost Prefix**; **(4) Ép kiểu ngầm** (cột `VARCHAR` truyền số nguyên); **(5) Bảng quá nhỏ hoặc selectivity kém**; **(6) Thống kê `pg_stats` cũ**. Và bẫy cực hay gặp: **PostgreSQL KHÔNG tự tạo Index cho cột Foreign Key** (chỉ tự tạo cho PK và `UNIQUE`), nên ở `cinema-service` tụi em phải chủ động tạo `idx_hall_cinema_id` và `idx_seat_hall_id` để tránh `Seq Scan` khi `JOIN` hoặc `ON DELETE CASCADE`."*

3. 🔥 **Tech Lead hỏi vặn:** *"Trong `ShowtimeService.search()`, làm sao lọc tất cả suất chiếu trong 1 `LocalDate` (giờ Việt Nam) mà không bị mất Index trên `start_time`?"*
   - **Đỡ đòn:** *"Thay vì viết `WHERE DATE(start_time) = :date`, tụi em tính sẵn khoảng nửa mở `[fromInclusive, toExclusive)` ở tầng Java bằng `date.atStartOfDay(VIETNAM_ZONE).toInstant()` tới `date.plusDays(1)...`, rồi truy vấn **`WHERE start_time >= :from AND start_time < :to`** — giữ nguyên cột `start_time` sạch sẽ để ăn trọn `idx_showtime_start_time`!"*

</details>

#### Câu 19: Đọc `EXPLAIN (ANALYZE, BUFFERS)` cần soi những thông số nào? `Buffers`, `loops` và `external merge Disk` nói lên điều gì?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `EXPLAIN` thường chỉ là "đoán trên giấy", còn `EXPLAIN (ANALYZE, BUFFERS)` là **chạy thật và bấm giờ từng công đoạn**. Nó cho bạn thấy câu SQL đọc bao nhiêu trang từ RAM (`shared hit`) vs phải lôi từ ổ đĩa (`shared read`), lọc bỏ bao nhiêu dòng vô ích (`Rows Removed by Filter`), và cảnh giác một bước trông chỉ mất `0.4ms` nhưng lặp **`loops=10000`** thành **4 giây**!

2. 🎯 **Câu trả lời mẫu 30s:** *"Khi mổ xẻ `EXPLAIN (ANALYZE, BUFFERS)`, em đọc từ trong ra ngoài (node thụt sâu nhất chạy trước) và soi 5 chỉ số vàng:"*
   ```text
   Sort  (actual time=410.2..412.5 rows=20 loops=1)
     Sort Method: external merge  Disk: 18432kB       <-- 🔴 Tràn work_mem ra đĩa!
     -> Seq Scan on booking (rows=50 actual rows=480000 loops=1)  <-- 🔴 Lệch thống kê -> ANALYZE!
          Filter: (status = 'CONFIRMED')
          Rows Removed by Filter: 479980              <-- 🔴 Thiếu Index!
          Buffers: shared hit=120 read=9400           <-- 🔴 Đọc đĩa SSD quá nhiều!
   ```
   *"Tổng thời gian thực của 1 node = **`actual time × loops`** (rất hay gặp trong `Nested Loop`). Nếu thấy **`external merge Disk`**, dữ liệu sort đã vượt `work_mem` tràn ra ổ đĩa — cách trị tốt nhất là thêm Index khớp sẵn `ORDER BY` (như `idx_booking_user_created (user_id, created_at DESC)`) để xóa luôn bước `Sort`!"*

3. 🔥 **Tech Lead hỏi vặn:** *"Chạy `EXPLAIN ANALYZE` trên câu `DELETE` hoặc `UPDATE` trên môi trường thật có nguy hiểm gì không? Cách chạy an toàn?"*
   - **Đỡ đòn:** *"Cực kỳ nguy hiểm vì `EXPLAIN ANALYZE` **thực thi thật sự câu lệnh** — nếu chạy trần sẽ xóa/sửa dữ liệu thật ngay! Bắt buộc bọc trong **`BEGIN; EXPLAIN (ANALYZE, BUFFERS) DELETE ...; ROLLBACK;`** (và tránh chạy trên bảng nóng giờ cao điểm vì nó vẫn tạo lock tạm thời trước khi rollback)."*

</details>

#### Câu 20: Tại sao Deep Pagination (`OFFSET 100000 LIMIT 20`) làm sập hiệu năng? Keyset (Cursor) Pagination và `Slice` giải quyết ra sao?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `OFFSET 100000 LIMIT 20` giống việc bắt thủ thư đếm lần lượt **100.020 cuốn sách** từ đầu giá rồi vứt phăng 100.000 cuốn đầu chỉ để đưa bạn 20 cuốn cuối! Trang càng sâu càng chậm `O(N)`. Còn **Keyset Pagination** giống kẹp một cái bookmark ở cuối trang trước: lần sau bảo thẳng DB *"đưa tôi 20 cuốn đứng ngay sau mốc `(created_at, id)` này"* → nhảy thẳng bằng Index trong `O(log n)`!

2. 🎯 **Câu trả lời mẫu 30s:** *"Deep `OFFSET` chậm vì PostgreSQL vẫn phải quét và loại bỏ toàn bộ `OFFSET + LIMIT` dòng, chưa kể `Page<T>` của Spring Data luôn bắn thêm câu **`SELECT COUNT(*)`** rất đắt trên bảng lớn (và dễ trượt/lặp dòng khi có đơn mới chèn vào). Giải pháp là đổi sang **Keyset (Cursor) Pagination** kết hợp **`Slice<T>`** (lấy `limit + 1` dòng để biết `hasNext`, bỏ hẳn `COUNT(*)`), đồng thời chặn DoS tham số `size` ở tầng Service (như `MovieService` kẹp `size` tối đa `100`):"*
   ```sql
   -- ❌ Chậm O(N): SELECT ... FROM booking WHERE user_id = ? ORDER BY created_at DESC OFFSET 100000 LIMIT 20;
   -- ✅ Nhanh O(log N) với Index (user_id, created_at DESC, id DESC):
   SELECT * FROM booking
    WHERE user_id = :u AND (created_at, id) < (:lastTime, :lastId)
    ORDER BY created_at DESC, id DESC LIMIT 21;
   ```

3. 🔥 **Tech Lead hỏi vặn:** *"Vì sao trong điều kiện Keyset ở trên phải ghép cả `(created_at, id)` mà không chỉ dùng mỗi `created_at < :lastTime`?"*
   - **Đỡ đòn:** *"Vì 2 đơn hàng có thể tạo ra **cùng một micro-giây (`created_at` bằng nhau)** — nếu chỉ so sánh `created_at < :lastTime` sẽ bị **rơi mất dòng (skip rows)** ở ranh giới trang! Ghép thêm cột unique `id` làm tie-breaker đảm bảo thứ tự tuyệt đối duy nhất."*

</details>

---

### NHÓM E: MVCC, Isolation Levels & Locking (Câu 21 – 25)

#### Câu 21: Cơ chế MVCC trong PostgreSQL (`xmin`, `xmax`) hoạt động thế nào? Tại sao `autovacuum` sống còn với hệ thống?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** PostgreSQL giống một **cuốn sổ cái không bao giờ dùng tẩy xóa**. Khi Transaction A `UPDATE` đơn đặt vé từ `PENDING` sang `CONFIRMED`, Postgres không xóa đè dòng cũ mà đánh dấu dòng cũ hết hiệu lực (**`xmax`**) rồi viết thêm 1 dòng mới toanh (**`xmin`**). Nhờ đó trong lúc A chưa commit, Transaction B vào đọc vẫn đọc bản cũ sạch sẽ — **người đọc không khóa người ghi, người ghi không khóa người đọc**! Tuy nhiên dòng cũ chết đi (**dead tuples**) sẽ chất đống làm phình bảng, nên cần nhân viên dọn rác nền **`autovacuum`**.

2. 🎯 **Câu trả lời mẫu 30s:** *"PostgreSQL triển khai MVCC bằng các cột hệ thống ẩn **`xmin`** (TX tạo dòng) và **`xmax`** (TX xóa/cập nhật dòng) lưu trực tiếp trong tuple Heap. Mỗi Transaction nhìn dữ liệu qua một Snapshot nên đọc và ghi không chặn nhau. Vì mọi `UPDATE`/`DELETE` đều tạo **dead tuples** gây phình bảng (Table Bloat), tiến trình **`autovacuum`** sống còn cho 3 nhiệm vụ: (1) đánh dấu vùng trống của dead tuples để tái sử dụng mà không khóa bảng (khác `VACUUM FULL` khóa toàn bảng); (2) cập nhật Visibility Map cho `Index Only Scan`; (3) đóng băng XID ngăn thảm họa **Transaction ID Wraparound** sau ~2 tỷ giao dịch."*

3. 🔥 **Tech Lead hỏi vặn:** *"Một lập trình viên vô tình để một Transaction treo trạng thái `idle in transaction` suốt 4 tiếng trên Production. Nó ảnh hưởng gì tới `autovacuum`?"*
   - **Đỡ đòn:** *"`autovacuum` **không dám dọn bất kỳ dead tuple nào sinh ra sau thời điểm snapshot của giao dịch bị treo đó** vì sợ nó vẫn còn cần đọc! Bảng ghi nhiều như `booking` hay `outbox_event` sẽ phình dung lượng cực nhanh và làm suy giảm hiệu năng toàn bộ truy vấn. Bắt buộc cấu hình **`idle_in_transaction_session_timeout`** (VD `60s`) trên PostgreSQL."*

</details>

#### Câu 22: Phân biệt 5 hiện tượng tranh chấp: Dirty Read, Non-Repeatable Read, Phantom Read, **Lost Update** và **Write Skew**!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Dirty Read:** Đọc nhầm dữ liệu chưa commit (họ rollback là mình đọc dữ liệu ma).
   - **Non-Repeatable Read:** Trong 1 TX đọc cùng 1 dòng 2 lần ra 2 giá trị khác nhau (vì ở giữa có người `UPDATE` commit).
   - **Phantom Read:** Trong 1 TX `COUNT(*)` 2 lần ra số lượng dòng khác nhau (vì ở giữa có người `INSERT`/`DELETE` commit).
   - **Lost Update:** 2 người cùng đọc số dư `100k`, A cộng `20k` lưu `120k`, B cộng `30k` lưu đè `130k` → cập nhật của A **bốc hơi**!
   - **Write Skew:** Tinh vi hơn Lost Update vì 2 người **ghi vào 2 dòng KHÁC NHAU** nhưng cùng phá vỡ 1 quy tắc chung! Ví dụ 2 Admin cùng bấm tạo 2 suất chiếu trùng giờ trong cùng phòng `Hall 1`: cả 2 cùng check thấy chưa có suất nào trùng → cả 2 cùng `INSERT` 2 dòng `showtime` khác nhau → **trùng lịch chiếu dù chạy ở mức `REPEATABLE READ`**!

2. 🎯 **Câu trả lời mẫu 30s:** *"Ngoài 3 hiện tượng đọc chuẩn ANSI, 2 lỗi phá hỏng dữ liệu nguy hiểm nhất trên Production là **Lost Update** (2 TX cùng đọc-tính-ghi đè lên **cùng 1 dòng**, hay gặp ở `READ COMMITTED`) và **Write Skew** (2 TX đọc chung 1 điều kiện rồi ghi vào **2 dòng khác nhau** làm vỡ bất biến nghiệp vụ — vượt qua cả `REPEATABLE READ`!). Chống Lost Update dùng atomic update (`SET qty = qty - 1`), `@Version` hoặc `FOR UPDATE`; chống Write Skew phải nâng lên **`SERIALIZABLE`**, khóa bản ghi cha (`SELECT ... FOR UPDATE` trên bảng `hall`), hoặc dùng **Exclusion Constraint** của PostgreSQL."*

3. 🔥 **Tech Lead hỏi vặn:** *"Chính xác! Áp dụng vào `ShowtimeService.create()` trong `cinema-service`: hiện tại code gọi `existsOverlapping(hallId, start, end)` rồi `save(showtime)`. Làm sao bịt kín 100% lỗi Write Skew nếu 2 Admin tạo suất chiếu trùng giờ ở cùng 1 mili-giây?"*
   - **Đỡ đòn:** *"Có 2 cách chốt chặn tuyệt đối ở tầng PostgreSQL: (1) Lock bản ghi cha `SELECT id FROM hall WHERE id = :hallId FOR UPDATE` trước khi chạy `existsOverlapping` để tuần tự hóa thao tác trên cùng phòng chiếu; hoặc (2) Thêm **PostgreSQL Exclusion Constraint**: `EXCLUDE USING gist (hall_id WITH =, tstzrange(start_time, end_time) WITH &&)` — DB tự chặn mọi khoảng thời gian giao nhau ở mức nguyên tử!"*

</details>

#### Câu 23: So sánh trực diện **PostgreSQL** vs **MySQL (InnoDB)** về Isolation Level, MVCC, Phantom Read và Transactional DDL!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Đây là câu hỏi "tủ" của các Tech Lead muốn biết bạn thật sự hiểu PostgreSQL hay chỉ học chung chung. Nói gọn: **PostgreSQL** mặc định `READ COMMITTED`, cất bản cũ ngay trong bảng chính (nhờ `autovacuum` dọn), và rollback được cả lệnh sửa bảng (`ALTER TABLE`); còn **MySQL InnoDB** mặc định `REPEATABLE READ`, cất bản cũ ra ngăn riêng (`Undo Log`), dùng khóa khoảng (`Gap Lock`) chặn bóng ma, nhưng hễ chạy `ALTER TABLE` là tự động ép commit luôn!

2. 🎯 **Câu trả lời mẫu 30s:** *"4 điểm khác biệt quan trọng nhất giữa PostgreSQL và MySQL InnoDB:"*

   | Tiêu chí | PostgreSQL | MySQL (InnoDB) |
   |---|---|---|
   | **Isolation mặc định** | **`READ COMMITTED`** | **`REPEATABLE READ`** |
   | **Lưu phiên bản MVCC** | Lưu trực tiếp trong Heap (`xmin`/`xmax`) + **`autovacuum`** | Ghi đè tại chỗ + đẩy bản cũ vào **Undo Log** |
   | **Chống Phantom ở `REPEATABLE READ`** | **Snapshot Isolation** (không Gap Lock; đụng ghi cùng dòng → ném lỗi `40001` bắt retry) | **Next-Key Lock** (Record + Gap Lock → dễ dính deadlock khi concurrent `INSERT`) |
   | **Transactional DDL** | ✅ **Có** (Flyway lỗi giữa file tự rollback sạch cả `CREATE/ALTER`) | ❌ **Không** (DDL tự implicit commit) |

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu trong Spring Boot bạn đặt `@Transactional(isolation = Isolation.REPEATABLE_READ)` trên PostgreSQL, bạn phải code thêm gì để không bị lỗi 500 khi có 2 request sửa trùng dòng?"*
   - **Đỡ đòn:** *"Bắt buộc bổ sung **cơ chế Retry** (VD `@Retryable` với backoff ngắn) bắt `CannotAcquireLockException` / SQLState **`40001`** (`could not serialize access due to concurrent update`), vì PostgreSQL chọn hủy giao dịch đến sau thay vì để chờ như MySQL."*

</details>

#### Câu 24: So sánh Optimistic Locking (`@Version`) vs Pessimistic Locking (`SELECT ... FOR UPDATE`) và 4 quy tắc phòng chống Database Deadlock!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Optimistic Lock (`@Version`):** Lạc quan kiểu *"chắc chẳng ai tranh đâu"* — không khóa cửa lúc đọc, chỉ gắn số phiên bản (`version = 0`). Ai lưu trước nâng thành `version = 1`; người lưu sau gửi `WHERE version = 0` thấy sửa được `0` dòng là phát hiện ngay có người nhanh tay hơn → báo lỗi xung đột!
   - **Pessimistic Lock (`FOR UPDATE`):** Cẩn trọng kiểu *"khóa trái cửa ngay lúc bước vào"* — ai đến sau phải xếp hàng đợi cho tới khi bạn `COMMIT`.

2. 🎯 **Câu trả lời mẫu 30s:** *"**Optimistic Lock (`@Version`)** không giữ DB lock khi đọc, sinh `UPDATE ... SET version = version + 1 WHERE id = ? AND version = ?`, hợp với tải đọc nhiều và xung đột thấp/vừa (như `Booking` và `Payment` trong `cinema-booking` ngăn job hết hạn đánh nhau với webhook thanh toán). **Pessimistic Lock (`SELECT ... FOR UPDATE`)** khóa cứng dòng ngay khi đọc, hợp nơi xung đột cực cao (trừ số dư ví/tồn kho) nhưng dễ tạo hàng đợi và gây **Deadlock** (TX1 giữ A chờ B, TX2 giữ B chờ A). 4 quy tắc diệt Deadlock: **(1) Khóa tài nguyên theo thứ tự cố định** (VD sort danh sách mã ghế `A1 → A2` trước khi lock); **(2) Giữ Transaction cực ngắn**; **(3) Đặt `lock_timeout`**; **(4) Có Retry** khi gặp SQLState `40P01`."*

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu 1.000 người cùng bấm mua đúng 1 chiếc ghế VIP trong 1 giây mở bán suất hot, chọn `@Version` hay `FOR UPDATE`?"*
   - **Đỡ đòn:** *"Cả hai đều **không phù hợp làm tuyến đầu** khi 1.000 request đập thẳng DB: `@Version` làm 999 request đọc thừa rồi rollback/retry nát DB, còn `FOR UPDATE` làm 999 request xếp hàng ôm cạn HikariCP Pool! Chuẩn như `cinema-booking` là đưa **Redis Lua Atomic Lock** ra tuyến đầu chặn 999 request ngay trên RAM dưới 1ms, chỉ cho đúng 1 người thắng đi xuống PostgreSQL."*

</details>

#### Câu 25: Giải thích phép màu `SELECT ... FOR UPDATE SKIP LOCKED` trong `OutboxRelay` và kiến trúc **3 lớp phòng thủ chống bán trùng ghế** trong `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hình dung 3 nhân viên (`3 Pod`) cùng đứng trước khay 300 hóa đơn chưa gửi (`outbox_event`). Nếu dùng `FOR UPDATE` thường, nhân viên 1 cầm 100 tờ đầu thì 2 nhân viên kia phải **đứng khoanh tay chờ**! Còn với **`FOR UPDATE SKIP LOCKED`**, nhân viên 2 thấy 100 tờ đầu đang bị khóa thì **nhảy cóc bỏ qua**, lấy ngay tờ `101..200`, nhân viên 3 lấy ngay `201..300` — vừa tăng tốc song song gấp 3, vừa không bao giờ 2 pod gửi trùng 1 dòng!

2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `common-lib/OutboxRelay`, câu SQL kết hợp Partial Index `idx_outbox_unpublished` cho phép scale nhiều pod đẩy Kafka song song mà không block nhau:"*
   ```sql
   SELECT id, aggregate_id, topic, payload
     FROM outbox_event WHERE published_at IS NULL
    ORDER BY created_at LIMIT 100
      FOR UPDATE SKIP LOCKED;
   ```
   *"Còn để chống bán trùng ghế tuyệt đối, `cinema-booking` áp dụng **Phòng thủ 3 lớp (Defense in Depth)**:"*
   ```text
   Lớp 1 (Tuyến đầu < 1ms) : Redis Lua (hold_seats.lua) — kiểm tra & giữ ghế nguyên tử (TTL 10 phút).
   Lớp 2 (Chuyển trạng thái): JPA @Version trên Booking — chặn job hết hạn đụng độ webhook thanh toán.
   Lớp 3 (Chốt chặn cuối DB): UNIQUE (showtime_id, seat_code) trên bảng sold_seat — bất khả xâm phạm!
   ```

3. 🔥 **Tech Lead hỏi vặn:** *"Nếu sự cố làm Redis bị restart trắng tinh mất sạch key giữ ghế, Lớp 3 cứu hệ thống ra sao và khách thanh toán sau có bị mất tiền oan không?"*
   - **Đỡ đòn:** *"Không bao giờ có chuyện bán trùng ghế đã xác nhận vì trong `BookingSagaTxService.confirmOrRequestRefund()`, hệ thống `INSERT` vào `sold_seat` trước khi confirm đơn — đơn đến sau đụng `UNIQUE` constraint sẽ bị từ chối (hoặc kích hoạt Saga Compensation ghi `RefundRequested` hoàn tiền tự động cho khách). Đồng thời `SeatHoldStore` còn tự rebuild tập `seat:sold:{showtimeId}` từ DB khi Redis cache miss."*

</details>

---

## CHƯƠNG 4: 4 Case Study Tình Huống "Đời Thực Production" (Vòng Phỏng Vấn Sâu)

> Ở vòng phỏng vấn kỹ thuật sâu (mức 2 năm KN), Tech Lead thường không hỏi lý thuyết mà ném thẳng **sự cố Production**. Bí quyết ăn điểm tuyệt đối: trả lời theo đúng 4 nhịp **Khoanh vùng bằng công cụ → Bắt đúng bệnh gốc → Vá an toàn không downtime → Đo lại chứng minh**.

---

### Case 1: Tối thứ 7 cao điểm, API lịch sử đặt vé (`GET /api/bookings/me?page=0&size=20`) bỗng chậm từ 40ms lên 5 giây! Bạn điều tra và xử lý thế nào?
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

1. **Bước 1 — Khoanh vùng trong 60 giây đầu (Tuyệt đối không đoán mò!):**
   - Mở **Grafana Tempo (Distributed Tracing)** soi trace của 1 request 5 giây: độ trễ nằm ở API Gateway, Java GC Stop-The-World, HikariCP chờ Connection, hay câu SQL PostgreSQL?
   - Kiểm tra song song biểu đồ **HikariCP Active/Pending** và **PostgreSQL CPU/Disk I/O**.
2. **Bước 2 — Tìm đúng câu SQL thủ phạm & kiểm tra bệnh Hibernate:**
   - Trên PostgreSQL, truy vấn **`pg_stat_statements`** (xếp theo `total_exec_time` / `mean_exec_time`) và check **`pg_stat_activity`** xem có đang bị kẹt Lock (`wait_event_type = 'Lock'`) không.
   - Kiểm tra 2 căn bệnh kinh điển của Spring Data JPA:
     - **N+1 Query:** Lấy 20 `Booking` rồi Hibernate bắn thêm 20 câu `SELECT * FROM booking_seat WHERE booking_id = ?`? → Trị bằng **2-step ID query + `JOIN FETCH`** hoặc `@BatchSize`.
     - **Bẫy `HHH90003004` / Deep `OFFSET`:** Ai đó dùng `JOIN FETCH` chung với `Pageable` kéo toàn bộ bảng lên RAM, hoặc có user/bot gọi `?page=5000&size=20` hay `?size=100000`?
3. **Bước 3 — Khám bằng `EXPLAIN (ANALYZE, BUFFERS)`:**
   - Kiểm tra câu `SELECT ... FROM booking WHERE user_id = ? ORDER BY created_at DESC LIMIT 20`:
     - Có đang ăn đúng Index **`idx_booking_user_created ON booking (user_id, created_at DESC)`** hay bị tụt về `Seq Scan` / `Sort Method: external merge Disk`?
     - Soi `rows` ước lượng vs `actual rows` (nếu lệch hàng trăm lần → chạy `ANALYZE booking;`).
     - Soi câu `SELECT COUNT(*)` đi kèm `Page<T>` — trên bảng lớn, `COUNT(*)` thường tốn thời gian gấp nhiều lần câu `SELECT` chính!
4. **Bước 4 — Vá an toàn & Chứng minh bằng số liệu:**
   - Thêm/tối ưu Index bằng `CREATE INDEX CONCURRENTLY`, chuyển sang **Keyset Pagination + `Slice<T>`** (xóa `COUNT(*)`), clamp `size <= 50`, dùng **DTO Projection** bỏ cột nặng không dùng.
   - Chạy lại `EXPLAIN (ANALYZE, BUFFERS)` so sánh `Execution Time` & `Buffers` trước/sau, sau đó bắn tải bằng `k6` chứng minh p95 quay về `< 50ms`.

</details>

---

### Case 2: Bảng `booking` đang có 10 triệu dòng và nhận 500 req/s liên tục. Yêu cầu: (a) Đổi tên cột `phone` → `phone_number`, (b) Thêm Index `(showtime_id, status)`. KHÔNG được tắt server!
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

#### Phần (a) — Đổi tên cột Zero-Downtime bằng Expand-and-Contract
- ❌ **Cấm tuyệt đối:** Chạy `ALTER TABLE booking RENAME COLUMN phone TO phone_number;` — ngay giây tiếp theo, toàn bộ Pod bản cũ đang chạy song song trong K8s Rolling Update sẽ nổ 500 `column "phone" does not exist`!
- ✅ **4 pha triển khai an toàn:**
  1. **Pha 1 (Expand — Flyway `V3`):**
     ```sql
     SET lock_timeout = '2s'; -- Fail nhanh nếu gặp TX dài, cấm xếp hàng lock làm sập traffic!
     ALTER TABLE booking ADD COLUMN phone_number VARCHAR(20);
     ```
     *(Trên PostgreSQL 11+, thêm cột `NULLABLE` hoặc `DEFAULT` hằng số chỉ cập nhật metadata trong vài mili-giây, không rewrite 10 triệu dòng).*
  2. **Pha 2 (Dual-Write & Backfill):** Deploy code mới ghi đồng thời cả `phone` và `phone_number`, đọc ưu tiên `COALESCE(phone_number, phone)`. Chạy script backfill dữ liệu lịch sử theo từng batch **2.000 dòng/lần** kèm `sleep(50ms)` để `autovacuum` và đĩa I/O thở được.
  3. **Pha 3 (Switch Read & Lock Constraint nhẹ nhàng):** Deploy code chỉ đọc/ghi `phone_number`. Nếu cần ép `NOT NULL`, dùng trick 2 bước không giữ `ACCESS EXCLUSIVE` lock dài: `ADD CONSTRAINT chk_phone_nn CHECK (phone_number IS NOT NULL) NOT VALID;` rồi `VALIDATE CONSTRAINT chk_phone_nn;`.
  4. **Pha 4 (Contract — Flyway `V4`):** Sau khi chắc chắn 100% Pod đã lên bản mới và theo dõi ổn định, xóa cột `phone` cũ.

#### Phần (b) — Thêm Index không khóa bảng trên 10 triệu dòng
- ❌ **Cấm tuyệt đối:** `CREATE INDEX ...` thường — sẽ giữ `SHARE` lock chặn toàn bộ `INSERT/UPDATE/DELETE` trong suốt nhiều phút dựng Index → tê liệt toàn bộ luồng đặt vé!
- ✅ **Cách làm chuẩn Production với Flyway:**
  - Dùng **`CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_booking_showtime_status ON booking (showtime_id, status);`**.
  - 🔥 **Điểm cộng Senior ăn chắc suất đỗ:** PostgreSQL **cấm chạy `CONCURRENTLY` bên trong 1 Transaction block**, trong khi mặc định Flyway bọc mỗi file `.sql` trong 1 Transaction! Do đó bắt buộc thêm file cấu hình cạnh file SQL:
    ```properties
    # File: V5__add_idx_booking_showtime_status.sql.conf
    executeInTransaction=false
    ```
  - Nếu chạy giữa chừng bị lỗi để lại Index trạng thái `INVALID`, phải `DROP INDEX CONCURRENTLY` rồi tạo lại.

</details>

---

### Case 3: Đúng giây thứ 600 (hết hạn giữ vé 10 phút), `BookingExpiryJob` và Webhook thanh toán (`PaymentSucceeded`) cùng chạm vào đúng 1 đơn `booking`! Hệ thống xử lý thế nào?
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

Đây là kịch bản **Race Condition kinh điển của hệ thống đặt vé**, và `cinema-booking` xử lý kín kẽ nhờ bộ ba **ShedLock + JPA `@Version` Optimistic Locking + Saga Compensation**:

```text
t = 600.000s : Booking(id=B1, status=PENDING, version=0)
   ├── Luồng A (BookingExpiryService)  : đọc B1(PENDING, v=0) -> gọi booking.expire()
   └── Luồng B (BookingSagaTxService)  : đọc B1(PENDING, v=0) -> kiểm tra Inbox -> chèn sold_seat -> booking.confirm()
```

- **Kịch bản 1 — Luồng Thanh toán (B) commit trước 1 mili-giây:**
  1. B chèn thành công `sold_seat` (chốt lớp 3 `UNIQUE`), chạy `UPDATE booking SET status='CONFIRMED', version=1 WHERE id=B1 AND version=0` (`1 row updated`), ghi `BookingConfirmed` vào `outbox_event`, rồi **COMMIT**.
  2. Mili-giây sau, A gọi `saveAndFlush()` với điều kiện `WHERE id=B1 AND version=0` → **`0 rows updated`** → Hibernate ném **`OptimisticLockException`**!
  3. Transaction của A **ROLLBACK hoàn toàn**. Vì đoạn code nhả ghế Redis (`seatHoldStore.releaseSeats`) và bắn WebSocket `AVAILABLE` được bọc trong **`TransactionSynchronization.afterCommit()`**, nó **KHÔNG BAO GIỜ chạy**! Khách vẫn nhận vé + QR sạch sẽ.

- **Kịch bản 2 — Luồng Hết hạn (A) commit trước 1 mili-giây:**
  1. A cập nhật thành công `status='EXPIRED', version=1`, ghi `BookingExpired` vào outbox, **COMMIT**, rồi `afterCommit()` mới nhả ghế Redis cho người khác mua.
  2. Luồng Thanh toán (B) đến sau (gặp `OptimisticLockException` rồi Kafka retry đọc lại `B1` ở trạng thái mới) thấy **`booking.getStatus() == BookingStatus.EXPIRED`**.
  3. B tuyệt đối **không chèn `sold_seat`** (vì ghế đó có thể đã bị khách thứ 2 giữ rồi!), mà rẽ nhánh **Saga Compensation**: ghi sự kiện **`RefundRequested`** vào `outbox_event` → `payment-service` tự động hoàn tiền lại cho khách và `notification-service` gửi email thông báo!

- **Câu chốt ghi điểm:** *Dù bên nào thắng cuộc đua mili-giây, bất biến hệ thống luôn được bảo toàn: **Không bao giờ bán trùng ghế, không bao giờ mất tiền khách, không bao giờ lệch trạng thái Redis và PostgreSQL!***

</details>

---

### Case 4: Production bất ngờ nổ hàng loạt lỗi `HikariPool-1 - Connection is not available, request timed out after 30000ms`! Kể 5 nguyên nhân phổ biến nhất & cách khoanh vùng trong 5 phút!
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

> **Cảnh báo phỏng vấn:** Đừng bao giờ trả lời *"Em tăng `maximum-pool-size` từ 10 lên 200 ạ"*! Tăng pool quá lớn chỉ làm PostgreSQL chết ngộp vì tốn RAM + CPU context-switch trong khi nguyên nhân gốc vẫn còn nguyên.

**5 nghi phạm phổ biến nhất gây cạn sạch HikariCP Pool:**
1. **Gọi mạng / tác vụ chậm bên trong `@Transactional` (Số 1 ngoài đời thật!):** Gọi Feign/gRPC/Redis/Elasticsearch/SMTP bên trong `@Transactional` — khi dịch vụ ngoài chậm 15 giây, chỉ cần 10 request đồng thời là chiếm kín 10/10 Connection.
2. **Bật `spring.jpa.open-in-view: true` (OSIV):** Giữ Connection xuyên suốt quá trình render JSON hoặc gọi API phụ ở tầng Controller.
3. **SQL chậm hoặc Lock Contention trên PostgreSQL:** 1 câu query thiếu Index chạy 25 giây, hoặc 1 TX giữ Lock bảng/dòng khiến hàng loạt TX khác đứng đợi Lock trong khi vẫn ôm chặt HikariCP Connection.
4. **`Propagation.REQUIRES_NEW` gây Pool Starvation Deadlock:** 10 thread cùng chiếm 10 Connection ở TX cha và đồng loạt chờ Connection thứ 2 cho TX con → kẹt cứng đúng `30s` rồi nổ đồng loạt!
5. **Rò rỉ Connection (Connection Leak) hoặc Virtual Threads Pinning:** Gọi `DataSource.getConnection()` thủ công quên đóng trong `try-with-resources`, hoặc dùng `synchronized` bọc quanh JDBC I/O trên Java 21 làm ghim (pin) carrier thread.

**Quy trình khoanh vùng thần tốc trong 5 phút:**
1. **Bước 1 — Soi Grafana Metrics:** Kiểm tra `hikaricp_connections_active` (đang chạm trần `10/10`?), `hikaricp_connections_pending` (bao nhiêu luồng đang xếp hàng?), và đối chiếu thời điểm tăng đột biến với bản deploy hoặc độ trễ của dịch vụ phụ thuộc.
2. **Bước 2 — Bật HikariCP Leak Detection (lên staging/canary hoặc tạm prod):**
   ```yaml
   spring.datasource.hikari.leak-detection-threshold: 5000 # >5s in thẳng stack trace thủ phạm!
   ```
3. **Bước 3 — Chạy 1 câu SQL vàng trên PostgreSQL để phân loại ngay trong 10 giây:**
   ```sql
   SELECT pid, state, wait_event_type, wait_event,
          now() - xact_start AS tx_duration, left(query, 120)
     FROM pg_stat_activity
    WHERE datname = current_database() AND state <> 'idle'
    ORDER BY tx_duration DESC;
   ```
   - Thấy nhiều dòng **`state = 'active'`** lâu → Bệnh ở **PostgreSQL** (SQL thiếu Index, hoặc đang kẹt `wait_event_type = 'Lock'` → truy `pg_blocking_pids(pid)`).
   - Thấy nhiều dòng **`state = 'idle in transaction'`** lâu → Bệnh ở **ứng dụng Java** (đang ôm Connection đi gọi mạng, bật OSIV, dính `REQUIRES_NEW` Deadlock, hoặc Connection Leak)!

</details>

---

## CHƯƠNG 5: Thang Chấm Điểm Tự Đánh Giá & Tiêu Chí Mở Khóa Tuần 3

### Phiếu Tự Chấm Điểm Mock Interview (Tổng 35 Điểm)
> **Cách chấm trung thực:** Mỗi câu trong Chương 3 = **1 điểm** *(0,5đ đúng bản chất + 0,5đ có từ khóa chuẩn & ví dụ `cinema-booking`)*. Mỗi Case Study trong Chương 4 = **2,5 điểm**.

| Hạng mục | Số câu | Điểm tối đa | Điểm tự chấm của bạn | Câu còn vấp cần ôn lại |
|---|---|---:|---:|---|
| Nhóm A — Flyway & Schema (Câu 1–5) | 5 | 5,0 | ___ / 5,0 | |
| Nhóm B — JPA / Hibernate & REST (Câu 6–10) | 5 | 5,0 | ___ / 5,0 | |
| Nhóm C — `@Transactional` Chuyên sâu (Câu 11–15) | 5 | 5,0 | ___ / 5,0 | |
| Nhóm D — Index & `EXPLAIN ANALYZE` (Câu 16–20) | 5 | 5,0 | ___ / 5,0 | |
| Nhóm E — MVCC, Isolation & Locking (Câu 21–25) | 5 | 5,0 | ___ / 5,0 | |
| Chương 4 — 4 Case Study Production | 4 | 10,0 | ___ / 10,0 | |
| **TỔNG CỘNG** | **29** | **35,0** | **___ / 35,0** | |

### Bảng Xếp Hạng Năng Lực & Hành Động Tiếp Theo

| Mức điểm | Nhận xét của Tech Lead | Hành động khuyến nghị |
|---|---|---|
| **30 – 35 điểm** 🏆 | **Vững chuẩn Backend 2 năm KN!** Hiểu bản chất sâu, đọc được `EXPLAIN`, nhìn ra bẫy `@Transactional` & MVCC thực chiến. | Chúc mừng bạn! **Mở khóa ngay Tuần 3 (Redis Caching & Elasticsearch)**! |
| **22 – 29 điểm** ✅ | **Nền tảng tốt (Junior+ / sát Mid).** Còn lấn cấn vài điểm nâng cao như `Write Skew`, `REQUIRES_NEW` deadlock hoặc `Buffers`. | Đánh dấu 5–7 câu bị vấp, ôn lại 30 phút ngày mai rồi tiến vào Tuần 3. |
| **14 – 21 điểm** 🟡 | **Hiểu lờ mờ, dễ gãy khi bị hỏi vặn (Follow-up).** Chưa kết nối mượt giữa lý thuyết với code `cinema-booking`. | Xem lại đúng nhóm yếu trong `DAY_02_PART1..3`, `DAY_09`, `DAY_10` rồi tự nói lại thành tiếng. |
| **< 14 điểm** 🔴 | **Chưa nên vội nhảy sang Tuần 3.** Nền tảng DB còn hổng sẽ khiến phần Cache & Saga phía sau khó hiểu gấp đôi. | Dành 2 buổi đọc lại Chương 1 và tập nói to từng nhóm 5 câu/buổi cho tới khi vượt 22 điểm. |

### 6 Tiêu Chí "Mở Khóa Tuần 3 — Redis Caching & Elasticsearch"
Tick tự tin tối thiểu **5/6 ô** dưới đây là bạn đã hoàn toàn sẵn sàng bước sang **Ngày 15–21**:

- [ ] **Tiêu chí 1 (Flyway & Schema):** Trình bày trôi chảy `ddl-auto: validate`, `checksum`, Expand-and-Contract, `CREATE INDEX CONCURRENTLY`, `BIGSERIAL` vs `UUID`, `BigDecimal` & `TIMESTAMPTZ`.
- [ ] **Tiêu chí 2 (JPA & REST):** Nắm chắc Persistence Context / Dirty Checking / `flush` vs `commit`, 4 cách diệt N+1 (kèm `HHH90003004`), tắt OSIV, `@NotBlank` vs `@NotEmpty` và `VIA_DTO`.
- [ ] **Tiêu chí 3 (`@Transactional`):** Nhận diện tức thì Self-Invocation, Checked Exception không rollback, `UnexpectedRollbackException`, `REQUIRES_NEW` Pool Deadlock và biết đẩy side-effect sang `AFTER_COMMIT`.
- [ ] **Tiêu chí 4 (Index & `EXPLAIN`):** Thuộc lòng Leftmost Prefix, Partial/Covering Index, FK không tự có Index, đọc được `actual time × loops`, `Buffers`, `external merge Disk` và Keyset Pagination.
- [ ] **Tiêu chí 5 (MVCC & Locking):** So sánh rõ Postgres vs MySQL InnoDB, Lost Update vs Write Skew, `@Version` vs `FOR UPDATE` vs `FOR UPDATE SKIP LOCKED`, và vẽ lại trọn vẹn **3 lớp chống bán trùng ghế**.
- [ ] **Tiêu chí 6 (Phản xạ Production):** Giữ bình tĩnh và nói mạch lạc quy trình khoanh vùng khi API chậm 5 giây hoặc cạn HikariCP Pool dựa trên metrics + `pg_stat_activity` + `EXPLAIN`.

> 🚀 **Cầu nối sang Ngày 15 (Tuần 3):** Bạn vừa làm chủ toàn bộ sức mạnh — lẫn **giới hạn tự nhiên** — của PostgreSQL (ví dụ `LIKE '%keyword%'` ở `MovieRepository.searchByKeyword` hay hàng nghìn request đọc lặp lại danh sách phim đang chiếu). Tuần 3 sẽ mở khóa 2 "trợ thủ tăng tốc" ngay trên `movie-service`: **Redis Caching** (xử lý 3 thảm họa Avalanche / Penetration / Stampede) và **Elasticsearch** (Inverted Index + đồng bộ `AFTER_COMMIT` + Graceful Fallback)! Chúc bạn giữ vững nhịp học 90 ngày! 💪
