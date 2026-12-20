# Tài liệu tự học tại công ty — Gói 1 (Java Core, JVM, Concurrency & PostgreSQL Chuyên Sâu)

> **Dùng cho:** Đọc ban ngày khi không có máy cá nhân / Docker (`Ngày 4, 5, 6, 8, 9, 10` trong `ROADMAP_90_DAYS.md`).
> **Cách học hiệu quả ở công ty:** Mỗi ngày đọc kỹ **1 phần (~30–45 phút)**, cuối phần che đáp án lại tự nhẩm trả lời 3–4 câu hỏi phỏng vấn bằng lời của mình. Tối về nhà mới mở máy thực hành Lab!

---

## MỤC LỤC GÓI 1 (Đủ đọc cả 1 tuần đi làm)
1. **Phần 1 (Ngày 4):** Java Core — `equals`/`hashCode`, `HashMap`/`ConcurrentHashMap`, `String Pool`, `Optional`, Stream API
2. **Phần 2 (Ngày 5):** JVM Memory Model, Garbage Collector, Memory Leak & Giải mã cờ JVM trong Docker
3. **Phần 3 (Ngày 6):** Java Concurrency — `volatile`, `Atomic*`, `synchronized` vs `ReentrantLock`, `CompletableFuture`, `ThreadLocal`
4. **Phần 4 (Ngày 8):** PostgreSQL Index — B-Tree, Partial Index, Composite Index (Leftmost Prefix) & 6 lý do mất Index
5. **Phần 5 (Ngày 9):** Đọc hiểu `EXPLAIN ANALYZE` & Quy trình tối ưu SQL chậm 5 giây
6. **Phần 6 (Ngày 10):** PostgreSQL MVCC, Isolation Levels & Locking (`FOR UPDATE` vs `FOR UPDATE SKIP LOCKED`)

---

# PHẦN 1 (NGÀY 4) — JAVA CORE PHỎNG VẤN

## 1.1 Hợp đồng `equals()` và `hashCode()`
- **Quy tắc bắt buộc:**
  - Nếu `a.equals(b) == true` → **BẮT BUỘC** `a.hashCode() == b.hashCode()`.
  - Ngược lại, `a.hashCode() == b.hashCode()` thì `a.equals(b)` **có thể `false`** (*hash collision*).
- **Nếu chỉ override `equals()` mà quên `hashCode()`:** 2 object bằng nhau rơi vào 2 ngăn khác nhau trong `HashMap`/`HashSet` → `map.get(key)` trả về `null` dù dữ liệu có tồn tại!
- **Liên hệ dự án `cinema-booking`:**
  - Java 21 `record` (`EventEnvelope`, `SeatLine`) tự sinh chuẩn cả `equals()` & `hashCode()`.
  - Với JPA `@Entity`: **tránh dùng `@Data` của Lombok** (vì `@EqualsAndHashCode` mặc định có thể đụng field `LAZY` gây lỗi N+1 hoặc đổi hashCode sau khi `id` thay đổi từ `null` sang số).

## 1.2 Bên trong `HashMap` và `ConcurrentHashMap` (Java 8+)
### `HashMap`
- Lưu trữ bằng **mảng các Bucket** (mặc định `capacity = 16`, `loadFactor = 0.75`).
- Vượt ngưỡng `16 × 0.75 = 12` phần tử → **resize gấp đôi** (32, 64...) và băm lại (*rehash*).
- Khi `put(k, v)`:
  1. Tính `hash(k)` → tìm ngăn `index = (n - 1) & hash`.
  2. Ngăn trống → đặt thẳng vào (`O(1)`).
  3. Ngăn đã có phần tử (*collision*) → nối vào **LinkedList** (so sánh `equals()`, trùng key thì ghi đè value).
  4. **Từ Java 8:** Nếu 1 ngăn có **≥ 8 phần tử** (và kích thước mảng ≥ 64) → LinkedList tự chuyển thành **Red-Black Tree (Cây Đỏ-Đen)** → tìm kiếm giảm từ `O(n)` xuống **`O(log n)`**.

### `ConcurrentHashMap` vs `HashMap` vs `Hashtable`
- `HashMap`: **không** thread-safe (nhiều thread cùng `put` lúc resize có thể hỏng cấu trúc / mất dữ liệu).
- `Hashtable` / `Collections.synchronizedMap`: khóa **toàn bộ Map** ở mọi thao tác đọc/ghi → chậm.
- `ConcurrentHashMap` (Java 8+):
  - **Đọc (`get`)**: **không cần lock** (dùng `volatile`) → siêu nhanh.
  - **Ghi (`put`)**: dùng **CAS** khi bucket rỗng, hoặc chỉ `synchronized` **đúng node đầu của bucket đó** → các thread ghi vào bucket khác nhau chạy song song thoải mái.
  - **Lưu ý bẫy:** `ConcurrentHashMap` **cấm cả key `null` lẫn value `null`** (trong đa luồng, nếu `get(k)` trả `null` sẽ không phân biệt được là "key không tồn tại" hay "value là null").

## 1.3 `String`, String Pool & `StringBuilder`
- `String` là **`immutable`** vì: (1) dùng được **String Pool** tiết kiệm RAM, (2) thread-safe tự nhiên, (3) cache được `hashCode` (rất nhanh khi làm key `HashMap`), (4) bảo mật (URL DB, path không bị sửa lén).
- `==` so sánh **địa chỉ vùng nhớ**, `.equals()` so sánh **nội dung chuỗi**.
  - `String a = "cinema"; String b = "cinema";` → `a == b` là **`true`** (cùng trỏ String Pool).
  - `String c = new String("cinema");` → `a == c` là **`false`** (tạo object mới ngoài Heap), `a.equals(c)` là **`true`**.
- Nối chuỗi trong vòng lặp: dùng **`StringBuilder`** (single-thread, nhanh) thay vì `+` (tạo nhiều rác Heap).

## 1.4 `Optional` & Stream API
- **Bẫy `orElse()` vs `orElseGet()`:**
  ```java
  // ❌ orElse() LUÔN chạy fetchFromDb() kể cả khi opt CÓ giá trị!
  opt.orElse(fetchFromDb());

  // ✅ orElseGet() CHỈ chạy fetchFromDb() khi opt RỖNG!
  opt.orElseGet(() -> fetchFromDb());
  ```
- Chỉ dùng `Optional` cho **kiểu trả về** của hàm; không dùng làm field Entity/DTO hay tham số hàm.
- **Stream API:**
  - `filter`, `map`, `flatMap` là **LAZY** — chỉ chạy khi gọi terminal operation (`toList()`, `collect()`, `count()`, `findFirst()`).
  - `map`: biến 1 → 1 (`Movie → MovieDto`). `flatMap`: biến 1 → nhiều rồi **làm phẳng** thành 1 danh sách (`List<Hall>` → toàn bộ `List<Seat>`).
  - `stream.toList()` (Java 16+) trả về **Unmodifiable List** (gọi `.add()` sẽ nổ `UnsupportedOperationException`).

### Câu hỏi tự nhẩm Phần 1
1. Quên override `hashCode()` khi override `equals()` gây hậu quả gì?
2. `HashMap` Java 8 xử lý hash collision ra sao? Tại sao `ConcurrentHashMap` nhanh hơn `Hashtable`?
3. `orElse()` khác `orElseGet()` điểm nào?

---

# PHẦN 2 (NGÀY 5) — JVM MEMORY MODEL & GARBAGE COLLECTOR

## 2.1 Bản đồ bộ nhớ JVM
```text
+---------------------------------------------------------------+
|  HEAP (Dùng chung mọi Thread - nơi chứa mọi new Object())     |
|  +---------------------------+-----------------------------+  |
|  | Young Gen: Eden | S0 | S1 | Old Gen (Tenured)           |  |
|  +---------------------------+-----------------------------+  |
+---------------------------------------------------------------+
|  STACK (Riêng từng Thread)   |  METASPACE (Native Memory)     |
|  Biến local, khung gọi hàm   |  Metadata của class (.class)   |
+---------------------------------------------------------------+
```
- **Heap đầy** → `OutOfMemoryError: Java heap space`.
- **Stack đầy** (đệ quy vô hạn) → `StackOverflowError`.
- **Metaspace** (từ Java 8 thay PermGen): nằm ở **Native Memory** (ngoài Heap).
- **Tổng RAM container** = `Heap + Metaspace + (số Thread × Stack) + Direct/Native Memory`.

## 2.2 Vòng đời Object & Garbage Collector (GC)
1. Object mới tạo → vào **Eden**.
2. Eden đầy → chạy **Minor GC** (nhanh, vài ms): dọn ~90% object tạm (DTO, String của request), object còn sống chuyển sang **Survivor (S0/S1)**.
3. Sống sót qua nhiều vòng Minor GC → lên **Old Gen**.
4. Old Gen đầy → chạy **Major / Full GC** → gây **Stop-The-World (STW)** (toàn bộ app tạm dừng để dọn rác — gây spike latency/timeout!).

**3 loại GC phổ biến:**
- **G1GC** (mặc định Java 21): chia Heap thành các vùng nhỏ, cân bằng throughput & thời gian dừng → **chuẩn Production**.
- **SerialGC**: 1 thread, cực nhẹ RAM → dùng cho container nhỏ ở local (`docker-compose.yml`).
- **ZGC** (Java 21 Generational ZGC): dừng STW `< 1ms` ngay cả với Heap hàng chục GB.

## 2.3 Giải mã các cờ JVM trong dự án `cinema-booking`
Trích từ `Dockerfile` & `docker-compose.yml`:
```text
-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError
```
- **`-XX:MaxRAMPercentage=75` (hoặc `70`):** Lấy 75% giới hạn RAM của container làm Max Heap, **chừa 25% cho Metaspace + Stack + Native Memory** để không bị Linux giết bằng **OOMKilled (exit code `137`)**. Tự co giãn theo limit RAM trên Kubernetes!
- **`-XX:+ExitOnOutOfMemoryError`:** Gặp `OutOfMemoryError` thì thoát ngay lập tức để Kubernetes/Docker tự restart pod sạch (tránh "zombie pod" sống dở chết dở).

## 2.4 Memory Leak trong Java (dù có GC vẫn bị!)
GC chỉ dọn được object **không còn ai tham chiếu tới**. 3 nguyên nhân phổ biến nhất:
1. `static Map/List` nhét mãi không xóa (cache tự chế không có TTL/maxSize → nên dùng **Caffeine**).
2. Quên gọi **`ThreadLocal.remove()`** (như `MDC.remove()` trong `CorrelationIdFilter`).
3. Quên đóng Stream/Connection (không dùng `try-with-resources`).

**Dấu hiệu trên Grafana (`Cinema Overview`):** Biểu đồ **JVM Heap** hình răng cưa nhưng **đáy cứ bò dốc lên mãi** sau mỗi lần GC → chụp **Heap Dump** (`jmap` hoặc `-XX:+HeapDumpOnOutOfMemoryError`) mở bằng **Eclipse MAT** để tìm class rò rỉ.

### Câu hỏi tự nhẩm Phần 2
1. Vì sao trong container Docker 512 MB không đặt Heap = 512 MB mà đặt `-XX:MaxRAMPercentage=75`?
2. Minor GC khác Major/Full GC ở đâu? Stop-The-World ảnh hưởng gì tới API?
3. Kể 3 nguyên nhân gây Memory Leak trong Java và cách phát hiện trên Production.

---

# PHẦN 3 (NGÀY 6) — JAVA CONCURRENCY NỀN TẢNG

## 3.1 `volatile` vs `Atomic*` vs Lock
- **`volatile`** chỉ giải quyết **Visibility** (ép đọc/ghi thẳng lên RAM chính thay vì CPU Cache). **KHÔNG** giải quyết Atomicity cho `count++` (vì `count++` gồm 3 bước đọc → +1 → ghi).
- **`AtomicInteger` / `AtomicLong`** giải quyết Atomicity cho 1 biến đơn bằng lệnh phần cứng **CAS (Compare-And-Swap)** không cần lock *(dùng thật trong `OutboxRelay.java` để đếm `pending`!)*.
- **Lock (`synchronized` / `ReentrantLock`)**: dùng khi cần bảo vệ nhiều dòng logic trong **cùng 1 JVM**.
- **Quan trọng:** Khi scale `booking-service` lên **3 pod Kubernetes**, `synchronized`/`ReentrantLock` **KHÔNG** chống bán trùng ghế được (vì mỗi pod là 1 JVM riêng) → phải dùng **Redis Lua Lock + DB Unique Constraint**.

## 3.2 `synchronized` vs `ReentrantLock` & Deadlock
- `synchronized`: tự nhả khóa khi lỗi, nhưng **không có `tryLock(timeout)`** và gây **Thread Pinning** với Virtual Threads trên Java 21 nếu bên trong có I/O.
- `ReentrantLock`: có `tryLock(timeout)`, fair lock, **không gây Pinning** trên Java 21, nhưng **bắt buộc** mở khóa trong `finally { lock.unlock(); }`.
- **Deadlock:** Thread 1 giữ Khóa A chờ Khóa B; Thread 2 giữ Khóa B chờ Khóa A.
  → **Cách tránh:** (1) Luôn khóa theo **thứ tự cố định** (VD sort mã ghế `A1 → A2`), hoặc (2) dùng `tryLock(timeout)`.

## 3.3 `ExecutorService`, `CountDownLatch`, `CompletableFuture` & `ThreadLocal`
- **`Runnable`** (`void`) vs **`Callable<V>`** (trả về `Future<V>`, ném được exception).
- **`CountDownLatch`:** Vạch xuất phát đồng loạt — dùng trong `BookingServiceIT` để ép 50 thread lao vào tranh 1 ghế đúng 1 mili-giây.
- **`CompletableFuture`:** Chạy nhiều tác vụ I/O song song rồi gộp kết quả (`CompletableFuture.allOf(f1, f2).join()`), giảm tổng latency từ `T1 + T2` xuống `max(T1, T2)`. *(Với tác vụ I/O, truyền Executor riêng để không chiếm dụng `ForkJoinPool.commonPool()`).*
- **`ThreadLocal`:** Biến riêng cho từng thread — dùng ngầm trong **`MDC`**, **`SecurityContextHolder`**, và **Spring Transaction**. Luôn gọi `.remove()` trong `finally`!

### Câu hỏi tự nhẩm Phần 3
1. Tại sao `volatile int x = 0; x++;` vẫn sai khi nhiều thread cùng chạy?
2. `ReentrantLock` hơn `synchronized` những điểm gì (đặc biệt trên Java 21)?
3. Làm sao tránh Deadlock khi 2 người cùng đặt nhiều ghế `[A1, A2]` và `[A2, A1]`?

---

# PHẦN 4 (NGÀY 8) — POSTGRESQL INDEX CHUYÊN SÂU

## 4.1 Các loại Index dùng trong `cinema-booking`
1. **B-Tree** *(mặc định)*: tìm kiếm `O(log n)` cho `=`, `<`, `>`, `BETWEEN`, `ORDER BY`, `LIKE 'abc%'`.
2. **Partial Index (`WHERE ...`)** — trích từ `outbox_event`:
   ```sql
   CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;
   ```
   → Chỉ lập mục lục các dòng chưa gửi (vài chục dòng thay vì 10 triệu dòng lịch sử) → nhỏ gọn trong RAM, quét `< 1ms`!
3. **Unique Index:** `UNIQUE(showtime_id, seat_code)` trên `sold_seat` → vừa tăng tốc truy vấn vừa chống bán trùng ở tầng DB.
4. **GIN Index:** cho `JSONB`, mảng, full-text search.

## 4.2 Composite Index & Quy tắc **Leftmost Prefix**
Trích từ `cinema-service/V1__init.sql`:
```sql
CREATE INDEX idx_showtime_movie_start ON showtime (movie_id, start_time);
CREATE INDEX idx_showtime_start_time  ON showtime (start_time);
```
- Index `(A, B, C)` dùng được cho `(A)`, `(A, B)`, `(A, B, C)`.
- **KHÔNG** dùng được cho `(B)` hoặc `(C)` nếu thiếu cột đầu `A` → vì vậy phải tạo thêm `idx_showtime_start_time` khi user lọc chỉ theo ngày!
- **Thứ tự cột chuẩn:** đặt cột so sánh **`=`** trước (`movie_id = 1`), cột so sánh khoảng **`>` / `<` / `BETWEEN`** sau (`start_time >= ...`).
- **Covering Index (`Index Only Scan`):** mọi cột trong `SELECT` đã nằm sẵn trong Index → không cần nhảy xuống bảng chính.

## 4.3 6 nguyên nhân làm mất tác dụng Index
1. **Bọc hàm quanh cột có Index:** ❌ `WHERE DATE(start_time) = '2026-12-19'` → sửa thành ✅ `WHERE start_time >= ... AND start_time < ...`.
2. **`LIKE '%keyword%'`** (dấu `%` ở đầu) → phải dùng Elasticsearch hoặc GIN `pg_trgm`.
3. **Vi phạm Leftmost Prefix** (bỏ qua cột đầu của Composite Index).
4. **Ép kiểu ngầm** (cột `VARCHAR` nhưng truyền số nguyên).
5. **Bảng quá nhỏ** hoặc lọc ra > 20–30% bảng → PostgreSQL chủ động chọn `Seq Scan`.
6. **Trade-off:** Quá nhiều Index làm **chậm `INSERT`/`UPDATE`/`DELETE`** và tốn RAM/đĩa.

### Câu hỏi tự nhẩm Phần 4
1. Vì sao không nên viết `WHERE LOWER(email) = ...` nếu chỉ có B-Tree index trên `email`?
2. Tại sao bảng `outbox_event` dùng Partial Index `WHERE published_at IS NULL`?
3. Khi nào nên đặt cột A trước cột B trong Composite Index `(A, B)`?

---

# PHẦN 5 (NGÀY 9) — ĐỌC HIỂU `EXPLAIN ANALYZE` & TỐI ƯU SQL CHẬM

## 5.1 4 kiểu Scan (từ nhanh → chậm)
1. ⚡ **`Index Only Scan`**: đọc thẳng từ Index, không đụng bảng chính.
2. ✅ **`Index Scan`**: tra B-Tree rồi lấy vài dòng ở bảng chính.
3. 🟡 **`Bitmap Index Scan` + `Bitmap Heap Scan`**: gom trang đĩa rồi đọc theo lô.
4. 🔴 **`Seq Scan`**: quét toàn bộ bảng — **nguy hiểm** khi bảng lớn!

## 5.2 Đọc 4 thông số chính trong `EXPLAIN (ANALYZE, BUFFERS)`
```text
Seq Scan on booking (cost=0.00..15420.00 rows=5 width=120)
                    (actual time=42.10..185.30 rows=3 loops=1)
  Filter: (user_id = 'user1' AND status = 'CONFIRMED')
  Rows Removed by Filter: 499997   <-- Đọc 500k dòng chỉ để giữ 3 dòng!
Execution Time: 185.42 ms
```
- `actual time = dòng đầu .. dòng cuối` (nhớ nhân `loops` nếu `loops > 1`).
- `Rows Removed by Filter` càng lớn → càng thiếu Index!
- `rows` ước lượng lệch quá xa `actual rows` → cần chạy `ANALYZE tên_bảng;`.
- `shared hit` (đọc RAM) vs `shared read` (đọc đĩa SSD).
- ⚠️ Chạy `EXPLAIN ANALYZE` với `UPDATE`/`DELETE` phải bọc trong `BEGIN; ...; ROLLBACK;`.

## 5.3 Kịch bản 4 bước trả lời phỏng vấn: *"SQL / API chạy 5 giây, xử lý thế nào?"*
1. Khoanh vùng bằng **Grafana Tempo** / `pg_stat_statements` tìm đúng câu SQL chậm.
2. Kiểm tra N+1 (Hibernate) và chạy `EXPLAIN (ANALYZE, BUFFERS)`.
3. Tối ưu: sửa N+1 bằng `JOIN FETCH`, thêm Composite/Partial Index, bỏ hàm quanh cột `WHERE`, đổi `OFFSET 100000` sang **Keyset/Cursor Pagination** (`WHERE id > :lastId LIMIT 20`), dùng DTO Projection thay vì `SELECT *`.
4. Đo lại bằng `EXPLAIN ANALYZE` + k6 để có số liệu trước/sau.

---

# PHẦN 6 (NGÀY 10) — POSTGRESQL MVCC, ISOLATION LEVELS & LOCKING ⭐

## 6.1 MVCC (Multi-Version Concurrency Control) là gì?
- Đây là lý do PostgreSQL rất mạnh khi nhiều người đọc và ghi cùng lúc: **Người đọc KHÔNG khóa người ghi, và người ghi KHÔNG khóa người đọc!**
- Khi Transaction A `UPDATE` 1 dòng nhưng chưa commit, PostgreSQL **không ghi đè trực tiếp**, mà tạo ra **1 phiên bản (tuple) mới** của dòng đó. Transaction B đọc cùng lúc vẫn đọc bản cũ sạch sẽ (không bị chờ khóa và không bị Dirty Read).
- *(Lưu ý phụ: các phiên bản cũ chết đi gọi là **dead tuples** — tiến trình nền **`VACUUM` / `autovacuum`** của PostgreSQL có nhiệm vụ dọn dẹp chúng định kỳ!)*

## 6.2 3 hiện tượng tranh chấp & 4 mức Isolation
1. **Dirty Read:** Đọc phải dữ liệu chưa commit của transaction khác (nếu họ rollback thì bạn đọc dữ liệu ma!). → *PostgreSQL KHÔNG BAO GIỜ bị Dirty Read kể cả ở mức thấp nhất!*
2. **Non-Repeatable Read:** Trong cùng 1 transaction, bạn `SELECT` dòng A hai lần ra **2 giá trị khác nhau** (vì ở giữa có người khác `UPDATE` và commit).
3. **Phantom Read:** Trong cùng 1 transaction, bạn chạy `SELECT COUNT(*) WHERE ...` hai lần ra **số lượng dòng khác nhau** (vì ở giữa có người khác `INSERT`/`DELETE` và commit).

| Mức Isolation | Dirty Read | Non-Repeatable Read | Phantom Read | Ghi chú |
|---|---|---|---|---|
| **`READ COMMITTED`** *(Mặc định PostgreSQL)* | Không bị | Có thể bị | Có thể bị | Nhanh nhất, cân bằng nhất cho đa số web app |
| **`REPEATABLE READ`** *(Mặc định MySQL InnoDB)* | Không bị | Không bị | Không bị *(trên Postgres)* | Dùng snapshot cố định từ đầu transaction; nếu 2 tx cùng sửa 1 dòng → tx sau bị lỗi serialization phải retry |
| **`SERIALIZABLE`** | Không bị | Không bị | Không bị | Chặt nhất như chạy tuần tự từng tx → chậm, nhiều retry |

## 6.3 Pessimistic Lock vs Optimistic Lock & Phép màu `FOR UPDATE SKIP LOCKED` ⭐

### 1. Optimistic Lock (`@Version` — dùng trong `Booking.java` & `Payment.java`)
- **Tư duy:** Tin rằng ít xung đột nên **không khóa lúc đọc**. Thêm cột `version` (int).
- Lúc cập nhật, Hibernate tự sinh:
  ```sql
  UPDATE booking SET status = 'EXPIRED', version = 2 WHERE id = ? AND version = 1;
  ```
- Nếu giữa chừng luồng thanh toán đã đổi `version` thành `2` → câu `UPDATE` trên sửa được **`0` dòng** → Hibernate ném **`OptimisticLockException`**!
- **Dùng khi:** Đọc nhiều, xung đột ít/vừa (như tránh job hết hạn đụng nhau với webhook thanh toán).

### 2. Pessimistic Lock (`SELECT ... FOR UPDATE`)
- **Tư duy:** Lo sẽ xung đột cao nên **khóa cứng dòng đó ngay lúc `SELECT`** cho đến khi `COMMIT`/`ROLLBACK`. Transaction khác chạm vào dòng đó phải **đứng đợi**.
- **Nhược điểm:** Dễ gây nghẽn hàng chờ hoặc **Deadlock** nếu khóa nhiều dòng không theo thứ tự.

### 3. `SELECT ... FOR UPDATE SKIP LOCKED` (Dùng thật trong `OutboxRelay.java`!)
Trích đúng câu SQL trong `common-lib/.../outbox/OutboxRelay.java`:
```sql
SELECT id, aggregate_id, topic, payload
  FROM outbox_event
 WHERE published_at IS NULL
 ORDER BY created_at
 LIMIT 100
 FOR UPDATE SKIP LOCKED;
```
- **Tại sao `SKIP LOCKED` cực kỳ thần thánh khi scale 3 pod `booking-service`?**
  - Nếu dùng `FOR UPDATE` thường: Pod 1 khóa 100 dòng đầu → Pod 2 và Pod 3 phải **đứng chờ** Pod 1 gửi Kafka xong!
  - Với **`FOR UPDATE SKIP LOCKED`**: Pod 1 khóa dòng `1..100` → Pod 2 đi qua thấy dòng `1..100` đang bị khóa thì **NHẢY CÓC BỎ QUA (`SKIP LOCKED`)**, lấy luôn dòng **`101..200`** xử lý song song → Pod 3 lấy luôn **`201..300`**!
  - 👉 **Vừa xử lý song song cực nhanh, vừa KHÔNG bao giờ 2 pod cùng nhặt 1 dòng outbox một lúc!**

### Câu hỏi tự nhẩm Phần 6
1. MVCC trong PostgreSQL giúp người đọc và người ghi không chặn nhau như thế nào? `autovacuum` để làm gì?
2. So sánh Optimistic Lock (`@Version`) và Pessimistic Lock (`FOR UPDATE`) — khi nào chọn cái nào?
3. Trong `OutboxRelay`, `FOR UPDATE SKIP LOCKED` khác gì `FOR UPDATE` thường khi chạy nhiều replica?

---

## BẢNG TÓM TẮT LỊCH HỌC PHÙ HỢP CÔNG TY vs Ở NHÀ (CHO CÁC TUẦN SAU)

| Giai đoạn | 🏢 Đọc file `.md` ở công ty (Lý thuyết + Thiết kế) | 🏠 Tối / Cuối tuần ở nhà (Mở máy + Docker) |
|---|---|---|
| **Tuần 1–2** | Ngày 4, 5, 6, 8, 9, 10 *(đã có trọn bộ trong file này!)* | Làm Lab Unit Test `common-lib`, chạy `psql` + `EXPLAIN ANALYZE` trên `cinema_db`, chạy `MovieServiceIT` & `CinemaServiceIT` |
| **Tuần 3–4** | Lý thuyết Redis Cache 3 lỗi, Elasticsearch + CDC, gRPC vs REST, Circuit Breaker, Contract Test | Tắt ES test fallback, tắt `movie-service` xem Circuit Breaker, phá thử Contract Test |
| **Tuần 5–8** | Lý thuyết Race Condition, Redis Lua, Kafka internals, Outbox/Inbox, Saga compensation, Idempotency, HMAC, OAuth2 PKCE | Phá thử test 50 luồng `BookingServiceIT`, tắt Kafka 30s test Outbox, test WebSocket 2 tab + Virtual Queue |
| **Tuần 9–12** | Docker layers, Linux/Networking, PromQL, K8s Probes/HPA, Terraform, System Design 3 bài, viết bullet CV | Chạy k6 `browse.js` + `seat-race.js`, xem Grafana Tempo↔Loki, deploy Minikube, code Mini Capstone |

> Hết tuần này khi đọc xong **Gói 1**, chỉ cần nhắn tôi *"Tạo gói đọc ở công ty số 2 (Redis, ES, gRPC, Concurrency, Kafka/Outbox)"* — tôi đóng gói tiếp gửi bạn! Chúc bạn ngày mai đi làm & học thật hiệu quả! 💪
