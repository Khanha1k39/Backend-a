# NGÀY 10 — PostgreSQL MVCC, Transaction Isolation Levels & Locking (`@Version`, `FOR UPDATE`, `FOR UPDATE SKIP LOCKED`)

> **Mục tiêu Ngày 10:** Hiểu sâu cách PostgreSQL xử lý hàng trăm transaction đọc/ghi đồng thời mà không hỏng dữ liệu — nền tảng trực tiếp để hiểu **Concurrency & Outbox** trong `cinema-booking`.
> **File trong dự án mở đọc song song:**
> - `booking-service/src/main/java/com/cinema/booking/domain/Booking.java` (`@Version` dòng 85–87, `@BatchSize` dòng 91)
> - `booking-service/src/main/java/com/cinema/booking/domain/SoldSeat.java` (`UNIQUE(showtime_id, seat_code)`)
> - `booking-service/src/main/java/com/cinema/booking/application/BookingExpiryService.java` (xử lý xung đột hết hạn vs thanh toán)
> - `common-lib/src/main/java/com/cinema/common/outbox/OutboxRelay.java` (`FOR UPDATE SKIP LOCKED` dòng 23–30)

---

## PHẦN 1: MVCC (Multi-Version Concurrency Control) là gì?

### 1.1 Ý tưởng cốt lõi (Ví dụ đời thường)
Tưởng tượng có 1 **cuốn sổ kế toán**:
- **Cách cũ (khóa toàn bộ sổ):** Anh A đang sửa trang 10 nhưng chưa xong → chị B muốn **đọc** trang 10 phải đứng chờ anh A ký xong mới được xem → cực chậm!
- **Cách của PostgreSQL (MVCC — Quản lý nhiều phiên bản):**
  - Khi anh A `UPDATE` dòng ghế `booking #123` (chưa commit), PostgreSQL **KHÔNG ghi đè trực tiếp lên bản cũ**. Thay vào đó, nó **tạo ra 1 bản sao mới (version mới)** của dòng đó ghi chú *"được tạo bởi tx A"*.
  - Cùng lúc đó, chị B chạy `SELECT` → PostgreSQL thấy tx A chưa commit nên **đưa cho chị B đọc bản cũ sạch sẽ**!
  - 👉 **Nguyên tắc vàng của MVCC:** **Người đọc KHÔNG chặn người ghi, và người ghi KHÔNG chặn người đọc!**

### 1.2 Hệ quả của MVCC: `Dead Tuples` & `VACUUM / autovacuum`
- Sau khi anh A `COMMIT`, bản cũ của dòng đó không còn ai đọc nữa → gọi là **Dead Tuple** (dòng chết, chiếm dung lượng ổ đĩa).
- Nếu 1 bảng bị `UPDATE` / `DELETE` hàng triệu lần (như bảng `outbox_event` hoặc `booking`) mà không dọn → bảng phình to (*table bloat*) và truy vấn chậm dần!
- PostgreSQL có tiến trình nền **`autovacuum`** tự động chạy định kỳ để:
  1. Đánh dấu vùng trống của Dead Tuples để tái sử dụng cho lần `INSERT` sau.
  2. Chạy `ANALYZE` cập nhật thống kê dữ liệu cho Query Planner (giúp `EXPLAIN` chọn đúng Index!).

---

## PHẦN 2: 3 Hiện tượng Tranh chấp Dữ liệu & 4 Mức Isolation

Khi 2 transaction chạy song song trên cùng 1 DB, có **3 lỗi kinh điển** (phải phân biệt rành mạch khi phỏng vấn!):

### 2.1 3 lỗi tranh chấp (Read Phenomena)
1. **Dirty Read (Đọc bẩn):**
   - Tx A sửa số dư từ `100k → 500k` (chưa commit).
   - Tx B đọc thấy `500k` rồi cho rút tiền.
   - Sau đó Tx A gặp lỗi **ROLLBACK** về `100k` → Tx B vừa đọc phải **dữ liệu ma chưa từng tồn tại!**
   - *(PostgreSQL KHÔNG BAO GIỜ cho phép Dirty Read ở bất kỳ mức nào!)*
2. **Non-Repeatable Read (Đọc lại ra khác):**
   - Tx A chạy `SELECT status FROM booking WHERE id = 1` → ra `PENDING`.
   - Ngay lúc đó Tx B `UPDATE status = 'CONFIRMED'` và **COMMIT**.
   - Trong cùng Tx A, chạy lại đúng câu `SELECT` đó lần 2 → lần này lại ra `CONFIRMED` (cùng 1 dòng, đọc 2 lần trong 1 transaction ra 2 kết quả khác nhau!).
3. **Phantom Read (Bóng ma):**
   - Tx A chạy `SELECT COUNT(*) FROM booking WHERE showtime_id = 1` → ra `10` đơn.
   - Ngay lúc đó Tx B `INSERT` thêm 1 đơn mới cho `showtime_id = 1` và **COMMIT**.
   - Trong cùng Tx A, chạy lại `SELECT COUNT(*)` lần 2 → ra `11` đơn (tự nhiên xuất hiện thêm 1 dòng "bóng ma"!).
4. **Lost Update (Mất cập nhật — cực nguy hiểm!):**
   - Cả Tx A và Tx B cùng đọc `balance = 100k` (hoặc cùng đọc `booking.status = PENDING`).
   - Tx A trừ `20k` → ghi `80k` và commit.
   - Tx B (vẫn đang nhớ `100k`) trừ `30k` → ghi đè `70k` và commit!
   - 👉 Đáng ra phải còn `50k`, nhưng lần cập nhật của Tx A đã bị **ghi đè mất trắng**!

### 2.2 Bảng 4 mức Transaction Isolation (Chuẩn SQL & PostgreSQL)

| Mức Isolation | Dirty Read | Non-Repeatable Read | Phantom Read | Cách hoạt động trên PostgreSQL |
|---|---|---|---|---|
| `READ UNCOMMITTED` | Không *(Postgres nâng lên thành READ COMMITTED)* | Có thể | Có thể | Trên Postgres hành xử y hệt `READ COMMITTED` |
| **`READ COMMITTED`** ⭐ *(Mặc định PostgreSQL)* | **Chặn ✅** | Có thể ❌ | Có thể ❌ | Mỗi **câu SQL** nhìn thấy dữ liệu đã commit tính tới lúc câu SQL đó bắt đầu |
| **`REPEATABLE READ`** *(Mặc định MySQL InnoDB)* | **Chặn ✅** | **Chặn ✅** | **Chặn ✅** *(trên Postgres)* | Cả **transaction** nhìn 1 ảnh chụp (*snapshot*) cố định từ lúc câu lệnh đầu tiên chạy. Nếu 2 tx cùng sửa 1 dòng → tx đến sau bị ném lỗi **`ERROR: could not serialize access due to concurrent update`** (phải retry!) |
| **`SERIALIZABLE`** | **Chặn ✅** | **Chặn ✅** | **Chặn ✅** | Mạnh nhất (chống cả *Write Skew*): đảm bảo kết quả giống hệt chạy tuần tự từng tx → tốn CPU & nhiều lỗi retry |

> 💡 **Câu hỏi phỏng vấn:** *"PostgreSQL mặc định là `READ COMMITTED`. Vậy có chống được Lost Update khi job hết hạn và webhook thanh toán cùng cập nhật 1 `booking` không?"*
> → **KHÔNG!** Ở `READ COMMITTED`, cả 2 cùng đọc `PENDING` rồi ghi đè lẫn nhau! Vì vậy ta BẮT BUỘC phải kết hợp **Lock** (Optimistic hoặc Pessimistic)!

---

## PHẦN 3: 3 Cơ Chế Locking Trong PostgreSQL & Spring Boot ⭐ (PHẦN ĂN TIỀN NHẤT!)

### 3.1 Optimistic Locking (`@Version`) — "Lạc quan: ít khi đụng, đụng thì báo lỗi!"
**Xem trực tiếp trong `Booking.java` dòng 85–87:**
```java
@Version
@Column(name = "version", nullable = false)
private long version;
```
**Cách hoạt động (từng mili-giây):**
Giả sử đúng giây thứ 600 (10 phút), **2 luồng cùng lao vào cập nhật `booking #123` (đang có `status = PENDING, version = 1`):**
- **Luồng 1 (Webhook thanh toán thành công):** đọc `booking` (`version = 1`), đổi sang `CONFIRMED`.
- **Luồng 2 (Job hết hạn `BookingExpiryJob`):** cũng đọc `booking` (`version = 1`), đổi sang `EXPIRED`.
- Khi Hibernate bắn lệnh `UPDATE`, nó **TỰ ĐỘNG** gài thêm `WHERE version = 1` và tăng `version = 2`:
  ```sql
  -- Luồng 1 chạy trước (thắng!):
  UPDATE booking SET status = 'CONFIRMED', version = 2
   WHERE id = '123' AND version = 1;
  --> Updated 1 row ✅ (COMMIT thành công!)

  -- Luồng 2 chạy sau 2ms:
  UPDATE booking SET status = 'EXPIRED', version = 2
   WHERE id = '123' AND version = 1;
  --> Updated 0 rows ❌ (vì version trong DB đã lên 2 rồi!)
  ```
- Hibernate thấy cập nhật được **`0` dòng** → lập tức ném **`ObjectOptimisticLockingFailureException`** → Luồng 2 rollback sạch sẽ, **tuyệt đối không bao giờ ghi đè `EXPIRED` lên đơn đã `CONFIRMED`!**

**Ưu & Nhược điểm:**
- ✅ **Ưu:** Không khóa dòng trong DB lúc `SELECT` → tốc độ đọc cực cao, không gây tắc hàng chờ hay Deadlock.
- ❌ **Nhược:** Nếu 1.000 người cùng tranh sửa 1 dòng (tranh chấp cực cao), 999 người bị lỗi phải retry → tốn tài nguyên.
- 👉 **Khi nào dùng:** Đọc nhiều, ít đụng độ cùng 1 bản ghi (như cập nhật 1 `Booking`, 1 `Payment`, sửa hồ sơ user).

---

### 3.2 Pessimistic Locking (`SELECT ... FOR UPDATE`) — "Bi quan: khóa cứng ngay từ lúc đọc!"
```sql
BEGIN;
SELECT * FROM wallet WHERE user_id = 'user1' FOR UPDATE;
-- Dòng của user1 bị KHÓA CỨNG! Mọi transaction khác chạy FOR UPDATE trên user1 phải ĐỨNG CHỜ!
UPDATE wallet SET balance = balance - 100000 WHERE user_id = 'user1';
COMMIT; -- Lúc này mới nhả khóa!
```
Trong Spring Data JPA, dùng annotation:
```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
Optional<Wallet> findByUserIdForUpdate(String userId);
```

**Ưu & Nhược điểm:**
- ✅ **Ưu:** Chắc chắn 100% không bị Lost Update kể cả khi tranh chấp rất cao (VD: trừ tiền ví điện tử).
- ❌ **Nhược:**
  1. Giảm throughput vì các transaction khác phải **đứng chờ xếp hàng** (giữ chặt connection HikariCP trong lúc chờ!).
  2. Dễ gây **Deadlock** nếu Tx 1 khóa dòng A rồi xin khóa dòng B, trong khi Tx 2 khóa dòng B rồi xin khóa dòng A!
  *(Mẹo chống Deadlock: luôn `ORDER BY id ASC` trước khi `FOR UPDATE`, hoặc set `lock_timeout`!)*

---

### 3.3 `SELECT ... FOR UPDATE SKIP LOCKED` — Vũ khí bí mật cho Job Queues & Outbox ⭐
**Xem trực tiếp trong `common-lib/.../outbox/OutboxRelay.java` dòng 23–30:**
```sql
SELECT id, aggregate_id, topic, payload
  FROM outbox_event
 WHERE published_at IS NULL
 ORDER BY created_at
 LIMIT 100
 FOR UPDATE SKIP LOCKED;
```

**So sánh thực tế khi scale `booking-service` lên 3 pod Kubernetes cùng chạy `OutboxRelay` mỗi 500ms:**

```text
Bảng outbox_event đang có 300 dòng chưa gửi: [1..100], [101..200], [201..300]

❌ Nếu KHÔNG có FOR UPDATE:
   Pod 1, Pod 2, Pod 3 cùng SELECT ra [1..100] -> Bắn trùng gấp 3 lần lên Kafka!

🟡 Nếu chỉ dùng FOR UPDATE (không có SKIP LOCKED):
   Pod 1 khóa [1..100] -> Pod 2 & Pod 3 đứng ĐỢI rảnh tay cho tới khi Pod 1 gửi xong!
   (Scale lên 3 pod nhưng tốc độ chỉ bằng 1 pod!)

✅ Dùng FOR UPDATE SKIP LOCKED (Dự án mình đang dùng!):
   - Pod 1 khóa và xử lý [1..100]
   - Pod 2 thấy [1..100] đang bị khóa -> NHẢY CÓC BỎ QUA -> khóa & xử lý [101..200] song song!
   - Pod 3 thấy [1..200] đang bị khóa -> NHẢY CÓC BỎ QUA -> khóa & xử lý [201..300] song song!
   -> Tốc độ x3, KHÔNG chặn nhau, KHÔNG bắn trùng song song!
```

*(Ngoài ra PostgreSQL còn có `FOR UPDATE NOWAIT`: nếu dòng đang bị khóa thì **báo lỗi ngay lập tức** chứ không đứng đợi — hay dùng khi muốn trả `409 Conflict` ngay cho user!)*

---

## PHẦN 4: So sánh tổng hợp — Khi nào dùng loại Lock nào? (Bảng chốt phỏng vấn)

| Kịch bản thực tế | Cơ chế chọn | Lý do |
|---|---|---|
| **1.000 người tranh 1 ghế xem phim** (nhiều pod) | **Redis Lua Lock** + **DB `UNIQUE(showtime_id, seat_code)`** | Chặn 999 request ngay trên RAM Redis (`< 1ms`), không cho đâm xuống DB; DB Unique làm chốt chặn cuối cùng nếu Redis lỗi |
| **Job hết hạn vs Webhook thanh toán** cùng sửa 1 Booking | **Optimistic Lock (`@Version`)** | Ít đụng độ, không khóa lúc đọc, đảm bảo chỉ 1 trong 2 luồng thắng |
| **Trừ tiền trong ví / tài khoản ngân hàng** | **Pessimistic Lock (`SELECT ... FOR UPDATE`)** | Tranh chấp cao trên cùng 1 dòng số dư, cần tuần tự tuyệt đối |
| **Nhiều pod cùng quét bảng `outbox_event` / job queue** | **`SELECT ... FOR UPDATE SKIP LOCKED`** | Xử lý song song nhiều worker mà không nhặt trùng dòng và không chờ nhau |

---

## PHẦN 5: 5 Câu Hỏi Tự Kiểm Tra Chốt Ngày 10

Che phần trên lại và tự trả lời bằng miệng:
1. MVCC trong PostgreSQL là gì? Tại sao người đọc không bị chặn khi người khác đang `UPDATE`? `autovacuum` sinh ra để làm gì?
2. Phân biệt nhanh: **Dirty Read**, **Non-Repeatable Read**, **Phantom Read**, và **Lost Update**.
3. Trong `Booking.java`, `@Version` sinh ra câu SQL `UPDATE` như thế nào để ngăn job hết hạn ghi đè lên booking vừa thanh toán thành công?
4. Khi nào nên dùng Optimistic Lock (`@Version`), khi nào nên dùng Pessimistic Lock (`FOR UPDATE`)? Làm sao tránh Deadlock khi dùng `FOR UPDATE` trên nhiều dòng?
5. Giải thích vì sao `OutboxRelay.java` dùng `FOR UPDATE SKIP LOCKED` thay vì `FOR UPDATE` thường khi hệ thống scale 3 replica?
