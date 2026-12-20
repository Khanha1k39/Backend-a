# NGÀY 2 — Flyway Migration, JPA/Hibernate (N+1, `open-in-view: false`) & `@Transactional` Chuyên Sâu

> **Mục tiêu Ngày 2:** Nắm trọn mảng bị hỏi nhiều nhất trong phỏng vấn Backend Spring Boot 2 năm (~40% câu hỏi kỹ thuật).
> **File trong dự án mở đọc song song:**
> - `cinema-service/src/main/resources/db/migration/V1__init.sql` & `V2__seed.sql`
> - `cinema-service/src/main/java/com/cinema/cinema/domain/Showtime.java`
> - `cinema-service/src/main/java/com/cinema/cinema/infrastructure/persistence/ShowtimeRepository.java`
> - `booking-service/src/main/java/com/cinema/booking/application/BookingSagaService.java`
> - `payment-service/src/main/java/com/cinema/payment/infrastructure/persistence/JdbcIdempotencyStore.java`

---

## PHẦN 1: Flyway Migration & Thiết kế Schema (`ddl-auto: validate`)

### 1.1 Tại sao Production CẤM dùng `ddl-auto: update`?
Khi mới học Spring Boot ta hay đặt `spring.jpa.hibernate.ddl-auto: update` để Hibernate tự tạo/sửa bảng. Lên Production, cách này **cực kỳ nguy hiểm** vì:
1. Hibernate **không biết đổi tên cột** (nó tạo thêm cột mới, bỏ mặc cột cũ → mất/lệch dữ liệu) và không xóa cột thừa an toàn.
2. Không kiểm soát được lịch sử phiên bản giữa máy Dev, Staging, Production.
3. Không tạo được các tính năng nâng cao của PostgreSQL (như Partial Index `WHERE published_at IS NULL` trên bảng `outbox_event`, hay seed data chuẩn).

**Giải pháp chuẩn đi làm (dự án mình dùng ở cả 4 service Postgres):**
- **`Flyway`** quản lý toàn bộ thay đổi cấu trúc DB bằng các file SQL đánh số: `V1__init.sql`, `V2__seed.sql`, `V3__...sql`.
- **`spring.jpa.hibernate.ddl-auto: validate`**: sau khi Flyway chạy xong, Hibernate chỉ **đối chiếu** xem class `@Entity` Java có khớp 100% với bảng/cột trong DB không — lệch 1 cột là dừng app báo lỗi ngay, tuyệt đối không tự ý sửa DB.

### 1.2 Flyway kiểm soát phiên bản DB như thế nào?
Mỗi lần app khởi động, Flyway nhìn vào bảng nhật ký **`flyway_schema_history`**:
```text
 installed_rank | version | description |    script    |  checksum  | success
----------------+---------+-------------+--------------+------------+---------
              1 | 1       | init        | V1__init.sql | -307300732 | t
              2 | 2       | seed        | V2__seed.sql | -652960108 | t
```
- **Lần boot 1 (DB trống):** Flyway tự tạo bảng `flyway_schema_history`, chạy `V1` → `V2`, tính mã băm (`checksum`) rồi ghi 2 dòng vào bảng.
- **Lần boot 2 (không có file mới):** Kiểm tra `checksum` của `V1`, `V2` trên đĩa có khớp bảng lịch sử không → khớp hết → bỏ qua, không chạy lại.
- **Có thêm file mới (`V3__...sql`, `V4__...sql`):** Chỉ chạy tuần tự `V3` rồi `V4`, ghi thêm 2 dòng vào bảng.
- **Nếu lỡ tay sửa 1 chữ trong `V1__init.sql` đã chạy:** Mã băm lệch với `-307300732` → Flyway **chặn khởi động app** (`Migration checksum mismatch`). **Quy tắc sống còn:** Không bao giờ sửa file migration cũ đã chạy; muốn sửa gì luôn tạo file mới `V3__...`.
- **Khi 2 dev đặt trùng `V3`:** Flyway báo lỗi ngay → đổi người sau sang `V4` (hoặc team đông thường đặt số theo ngày giờ `V202612210900__...sql`).
- **Khi 3 pod K8s cùng khởi động 1 lúc:** Flyway tự lấy DB lock (advisory lock) → chỉ 1 pod chạy migration, 2 pod kia tự đợi rồi thấy DB đã lên version mới nên bỏ qua an toàn.

### 1.3 5 chi tiết thiết kế DB chuẩn trong `cinema-service/V1__init.sql` & `V2__seed.sql`
1. **`ON DELETE CASCADE` vs `ON DELETE RESTRICT`:**
   - `hall → cinema`: `CASCADE` (xóa rạp thì xóa luôn phòng).
   - `showtime → hall`: **`RESTRICT`** (cấm xóa phòng nếu đã có suất chiếu → bảo vệ lịch sử vé đã bán!).
2. **Denormalization có chủ đích:** bảng `showtime` lưu `movie_id` (không có Foreign Key vì `movie` ở DB khác!) và lưu dư luôn `movie_title`, `poster_url` để danh sách suất chiếu không phải gọi mạng sang `movie-service`.
3. **Thời gian luôn dùng `TIMESTAMPTZ` (UTC):** lưu UTC trong DB, sang Frontend mới hiển thị `Asia/Ho_Chi_Minh` → không bao giờ lệch 7 tiếng khi deploy server ở Singapore/US.
4. **Tiền bạc luôn dùng `NUMERIC(12, 0)` + `BigDecimal`:** tuyệt đối không dùng `FLOAT`/`DOUBLE` vì sai số dấu phẩy động (`0.1 + 0.2 = 0.30000000000000004`).
5. **`SELECT setval(...)` ở cuối `V2__seed.sql`:**
   - Cột `id BIGSERIAL` dùng 1 máy bấm số thứ tự (**Sequence**) bắt đầu từ `1`.
   - Trong `V2__seed.sql`, ta chèn cứng `id = 1, 2` (không bấm máy) nên máy bấm số vẫn đang đứng ở `1`.
   - Phải gọi `setval(..., MAX(id), true)` để đẩy máy bấm số lên `2`, tránh việc lần sau Admin tạo rạp mới bị máy phát lại `id = 1` → lỗi trùng Primary Key!

---

## PHẦN 2: JPA/Hibernate — `LAZY` vs `EAGER`, Lỗi N+1 & `open-in-view: false`

### 2.1 Cái bẫy mặc định `EAGER` của JPA
| Quan hệ JPA | Mặc định FetchType | Khuyến nghị đi làm |
|---|---|---|
| `@ManyToOne`, `@OneToOne` | **`EAGER`** *(nguy hiểm!)* | Luôn ép về **`FetchType.LAZY`** |
| `@OneToMany`, `@ManyToMany` | **`LAZY`** | Giữ nguyên `LAZY` |

Xem `Showtime.java` dòng 44:
```java
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "hall_id", nullable = false)
private Hall hall;
```
→ Mặc định khi load `Showtime`, Hibernate **chưa** query bảng `hall`. Chỉ khi code cần `hall`, ta chủ động kéo bằng 1 câu `JOIN FETCH`.

### 2.2 Lỗi N+1 Query là gì & 4 cách diệt N+1
**Ví dụ lỗi N+1:** API `GET /api/showtimes` lấy 100 suất chiếu, sau đó vòng `for` gọi `s.getHall().getName()` và `s.getHall().getCinema().getName()`:
- **1 câu SQL:** `SELECT * FROM showtime` → trả về 100 dòng.
- **N câu SQL phát sinh thêm:** Trong vòng `for`, Hibernate tự bắn thêm 100 câu `SELECT * FROM hall WHERE id = ?` (+ thêm câu `SELECT * FROM cinema`)!
- Tổng cộng: **1 + N (hàng trăm câu SQL) chỉ cho 1 lần tải trang** → giết chết DB khi đông user!

**2 cách dự án đang dùng ngay trong `ShowtimeRepository.java`:**
1. **JPQL `JOIN FETCH` (dòng 30):**
   ```java
   @Query("SELECT s FROM Showtime s JOIN FETCH s.hall h JOIN FETCH h.cinema WHERE s.id = :id")
   Optional<Showtime> findByIdWithHallAndCinema(@Param("id") Long id);
   ```
   → Gom thành **đúng 1 câu SQL `INNER JOIN` duy nhất!**
2. **Criteria `root.fetch(...)` trong `Specification` (dòng 36–39):**
   ```java
   if (Long.class != query.getResultType() && long.class != query.getResultType()) {
       Fetch<Object, Object> hallFetch = root.fetch("hall", JoinType.INNER);
       hallFetch.fetch("cinema", JoinType.INNER);
       hallJoin = (Join<?, ?>) hallFetch;
   }
   ```
   *(Lưu ý dòng `if`: chỉ `fetch` cho câu `SELECT` lấy dữ liệu, KHÔNG `fetch` cho câu `SELECT COUNT(*)` phân trang, nếu không Hibernate báo lỗi!)*

**2 cách khác nên biết thêm khi phỏng vấn:**
3. **`@EntityGraph(attributePaths = {"hall", "hall.cinema"})`** đặt lên hàm Repository (gọn hơn viết JPQL).
4. **`@BatchSize(size = 50)`**: gom 100 câu `WHERE id = ?` lẻ tẻ thành 2 câu `WHERE id IN (1, 2, ..., 50)` (rất hữu ích khi có nhiều collection `@OneToMany` không `JOIN FETCH` cùng lúc được vì dính *MultipleBagFetchException* / tích Đề-các!).

### 2.3 Tại sao dự án tắt `spring.jpa.open-in-view: false`?
Mặc định Spring Boot bật **`open-in-view: true`** (OSIV — *Open Session In View*):
- Hibernate **giữ chặt 1 DB connection (từ HikariCP)** từ lúc request bước vào Controller cho tới tận khi trả xong JSON qua mạng cho client!
- **2 tác hại cực lớn:**
  1. **Cạn sạch HikariCP Pool (20 connections):** Trong lúc gọi API sang service ngoài (mất 1–2s) hoặc mạng client chậm, DB connection bị giữ chết không làm gì.
  2. **Giấu lỗi N+1:** Lúc Jackson chuyển Entity sang JSON ở Controller, nó âm thầm gọi `getHall()` → Hibernate lén bắn hàng trăm câu SQL ngay tại Controller mà dev không hay biết.
- **Tắt `open-in-view: false`:**
  - Hết hàm `@Transactional` ở `@Service` → **trả ngay DB connection về HikariCP**.
  - Ép dev map hết dữ liệu cần dùng sang **DTO (`record`)** ngay trong `@Service`. Nếu quên `JOIN FETCH` sẽ nổ **`LazyInitializationException`** ngay ở máy dev để sửa triệt để trước khi lên production!

---

## PHẦN 3: `@Transactional` Chuyên Sâu — 5 Bẫy Kinh Điển

### Bẫy 1: Cơ chế AOP Proxy & Lỗi **Self-Invocation** ⭐
Spring thực thi `@Transactional` bằng cách tạo **1 lớp vỏ Proxy** bọc ngoài Bean:
```text
Caller  --->  [ Spring Proxy: BEGIN TX ---> Service.method() ---> COMMIT / ROLLBACK ]
```
- **Lỗi Self-Invocation:** Nếu `hamA()` gọi `this.hamB()` (có `@Transactional`) **trong CÙNG 1 class**, lời gọi đi thẳng vào object thật, **KHÔNG đi qua lớp vỏ Proxy** → **`@Transactional` trên `hamB()` bị vô hiệu hoàn toàn!**
- Tương tự: gắn `@Transactional` lên hàm **`private`** cũng **không có tác dụng** (Proxy không override được hàm `private`).
- **Cách sửa chuẩn (xem `BookingSagaService.java`):** Tách ra **2 Bean riêng**:
  - `BookingSagaService` (không `@Transactional`) gọi `txService.confirmOrRequestRefund(...)` (có `@Transactional`).
  - Nhờ đi qua Proxy của `BookingSagaTxService`, nếu Transaction 1 lỗi trùng `sold_seat` (`DataIntegrityViolationException`), Transaction 1 rollback sạch sẽ → khối `catch` gọi tiếp `txService.compensateSoldSeatConflict(...)` mở **Transaction 2 mới hoàn toàn** để hủy booking và gửi `RefundRequested`!

### Bẫy 2: Quy tắc **Rollback**
- Mặc định `@Transactional` **CHỈ rollback** khi gặp **`RuntimeException`** (Unchecked) và **`Error`**.
- **KHÔNG rollback (vẫn COMMIT!)** nếu gặp **Checked Exception** (`IOException`, `Exception`). Muốn rollback hết phải ghi: `@Transactional(rollbackFor = Exception.class)`.
- **Bẫy nuốt lỗi:** Nếu bên trong hàm `@Transactional` bạn `try { ... } catch (Exception e) { log.error(...); }` mà **không ném lỗi ra lại** → Proxy thấy hàm chạy êm đẹp nên **VẪN COMMIT**!

### Bẫy 3: `@Transactional(readOnly = true)`
Dùng cho mọi hàm chỉ đọc (`MovieService.list`, `getById`, `search`):
1. Hibernate **tắt Dirty Checking** (không cần lưu bản sao snapshot Entity trong RAM để so sánh cuối transaction) → **nhanh hơn, tốn ít RAM hơn**.
2. Cho phép routing câu `SELECT` sang **DB Read Replica** (nếu có kiến trúc Master-Slave).

### Bẫy 4: **Propagation** — `REQUIRED` vs `REQUIRES_NEW`
- **`REQUIRED` *(mặc định)*:** Có transaction ngoài rồi thì **dùng chung**; chưa có thì mở mới. *(Nếu hàm con ném RuntimeException, toàn bộ transaction ngoài cũng bị đánh dấu `rollback-only` — kể cả hàm ngoài có `try/catch` bắt lại, lúc commit vẫn nổ `UnexpectedRollbackException`!)*
- **`REQUIRES_NEW`:** **Tạm dừng** transaction ngoài, mở **1 transaction con độc lập hoàn toàn** (và **lấy thêm 1 connection riêng** từ HikariCP!). Transaction con commit/rollback không ảnh hưởng transaction ngoài.
- **Ví dụ thật trong dự án (`JdbcIdempotencyStore.java`):**
  ```java
  this.requiresNewTx = new TransactionTemplate(transactionManager);
  this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  ```
  → `tryReserve()` commit ngay lập tức dòng giữ chỗ `idempotency_key` xuống DB để các request bấm đúp tới sau 10ms thấy ngay và trả `409 Conflict`!
- *(Cảnh báo phỏng vấn: lạm dụng `REQUIRES_NEW` lồng nhau dễ gây **cạn HikariCP pool / connection pool deadlock** vì 1 request chiếm 2–3 connection cùng lúc!)*

### Bẫy 5: Transaction Isolation (xem sâu ở Ngày 10)
- PostgreSQL mặc định là **`READ COMMITTED`** (chống Dirty Read, nhưng 2 transaction cùng đọc 1 ghế chưa bán vẫn cùng thấy trống → cần thêm Lock / Unique Constraint).

---

## PHẦN 4: 5 Câu Hỏi Tự Kiểm Tra Chốt Ngày 2

Che phần trên lại và tự trả lời bằng miệng (mỗi câu 30 giây):
1. Tại sao Production không dùng `ddl-auto: update` mà dùng Flyway + `ddl-auto: validate`? Chuyện gì xảy ra nếu sửa lại file `V1__init.sql` đã chạy?
2. Lỗi N+1 query là gì? Dự án `cinema-booking` đang diệt N+1 ở `ShowtimeRepository` bằng cách nào?
3. Tại sao phải đặt `spring.jpa.open-in-view: false`?
4. Trong cùng 1 class `OrderService`, hàm `a()` gọi `this.b()` (có `@Transactional`), khi `b()` ném `RuntimeException` thì DB có rollback không? Tại sao và sửa thế nào?
5. `Propagation.REQUIRED` khác `Propagation.REQUIRES_NEW` ở đâu? Kể 1 ví dụ thực tế trong dự án dùng `REQUIRES_NEW` và lưu ý về HikariCP khi dùng nó.
