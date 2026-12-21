# NGÀY 9 — `EXPLAIN (ANALYZE, BUFFERS)`, PostgreSQL Query Planner & Tối Ưu SQL Chậm Từ A → Z

> **Thời lượng đọc & nghiền ngẫm:** Trọn **1 ngày (6 – 8 tiếng)** — chia làm 4 block (mỗi block 1.5 – 2 tiếng).
> **Mục tiêu:** Sau hôm nay, bạn nhìn vào **bất kỳ kế hoạch thực thi (`EXPLAIN ANALYZE`) nào của PostgreSQL 16** cũng đọc ra ngay nút cổ chai nằm ở đâu, hiểu vì sao Query Planner chọn (hoặc *bỏ qua*) Index, tự phát hiện ra **5 điểm tối ưu SQL thật ngay trong chính repo `cinema-booking`**, và trả lời mượt câu hỏi phỏng vấn *"API chạy 5 giây trên production, em tối ưu thế nào?"*.
>
> **File trong repo mở đọc song song:**
> - `booking-service/src/main/resources/db/migration/V1__init.sql` & `BookingRepository.java`
> - `cinema-service/src/main/resources/db/migration/V1__init.sql` & `ShowtimeRepository.java`
> - `movie-service/src/main/resources/db/migration/V1__init.sql` & `MovieRepository.java`
> - `payment-service/src/main/resources/db/migration/V1__init.sql`

---

## Lịch học gợi ý trong 1 ngày (6 – 8 tiếng)
- **Block 1 (1.5 – 2 tiếng):** Chương 1 & 2 — Đường đi của 1 câu SQL trong PostgreSQL, `EXPLAIN` vs `EXPLAIN ANALYZE` vs `BUFFERS`, và cách đọc từng con số trong Plan Tree.
- **Block 2 (1.5 – 2 tiếng):** Chương 3 & 4 — Toàn tập 5 kiểu Scan (từ `Index Only Scan` → `Seq Scan`), 3 thuật toán `JOIN`, và `Sort` / `Aggregate` / `work_mem` (spill to disk).
- **Block 3 (1.5 – 2 tiếng):** Chương 5 & 6 — **Mổ xẻ thực chiến 6 câu SQL & Index thật trong `cinema-booking`** (bao gồm cả lỗi *Index dư thừa*, *Expression Index bị bỏ qua*, và *Partial Index không khớp*) + **Deep Pagination (`OFFSET` vs Keyset/Cursor Pagination)**.
- **Block 4 (1.5 – 2 tiếng):** Chương 7 & 8 — Quy trình điều tra SQL chậm 5 giây trên Production (`pg_stat_statements`, `auto_explain`, `Grafana Tempo`), **5 Bài tập đọc `EXPLAIN ANALYZE` bắt bệnh (có đáp án ẩn)** & **12 Câu hỏi phỏng vấn chuyên sâu**.

---

# CHƯƠNG 1: Đường đi của 1 câu SQL & Bên trong PostgreSQL Query Planner

Trước khi đọc `EXPLAIN`, bạn cần hiểu **PostgreSQL không chạy câu SQL một cách máy móc** — nó có một bộ não gọi là **Cost-Based Optimizer (Query Planner)**.

## 1.1 4 bước PostgreSQL xử lý 1 câu `SELECT`
```text
SQL text ("SELECT * FROM booking WHERE user_id = 'user1' ORDER BY created_at DESC")
   │
   ▼ 1. Parser (Kiểm tra cú pháp SQL & tên bảng/cột -> tạo Parse Tree)
   │
   ▼ 2. Rewriter (Áp dụng View / Rules)
   │
   ▼ 3. Planner / Optimizer ⭐ (BỘ NÃO)
   │    - Sinh ra nhiều phương án chạy khác nhau:
   │      Phương án A: Seq Scan toàn bảng + QuickSort
   │      Phương án B: Index Scan dùng idx_booking_user_created (đã sort sẵn!)
   │      Phương án C: Bitmap Index Scan + Bitmap Heap Scan
   │    - Tra bảng thống kê `pg_statistic` / `pg_stats` (do ANALYZE thu thập)
   │    - Tính TỔNG CHI PHÍ (Cost) của từng phương án -> CHỌN PHƯƠNG ÁN RẺ NHẤT!
   │
   ▼ 4. Executor (Thực thi cây Plan từ dưới lên trên và trả dòng về HikariCP)
```

## 1.2 "Cost" trong PostgreSQL tính theo đơn vị gì? (Không phải mili-giây!)
Rất nhiều ứng viên 2 năm tưởng `cost=0.00..15420.00` là thời gian (ms) → **SAI!**
- **Cost** là **đơn vị chi phí trừu tượng** (tương đối) mà PostgreSQL ước lượng dựa trên công thức:
  - Đọc 1 trang đĩa (8 KB page) tuần tự (`seq_page_cost`) = **`1.0`**
  - Đọc 1 trang đĩa ngẫu nhiên (`random_page_cost`) = **`4.0`** *(mặc định cho ổ HDD cũ! Trên SSD hiện đại người ta thường hạ `random_page_cost = 1.1` để Planner ưu tiên dùng Index hơn!)*
  - Xử lý CPU 1 dòng (`cpu_tuple_cost`) = **`0.01`**
  - Xử lý CPU 1 nhánh Index (`cpu_index_tuple_cost`) = **`0.005`**
- Vì bảng nhỏ (VD 112 dòng `showtime`) chỉ nằm gọn trong **2 trang đĩa (16 KB)**:
  - `Seq Scan`: đọc 2 trang × `1.0` = cost ~`2–4`.
  - `Index Scan`: đọc gốc B-Tree + lá B-Tree + nhảy ngẫu nhiên xuống trang bảng chính = cost ~`8–12`.
  - 👉 **Planner chọn `Seq Scan` là HOÀN TOÀN ĐÚNG!** Đừng thấy `Seq Scan` trên bảng 100 dòng mà hoảng — chỉ lo `Seq Scan` khi bảng có **hàng chục nghìn đến hàng triệu dòng**!

## 1.3 Tại sao Planner đôi khi chọn SAI kế hoạch? (`pg_stats` & `ANALYZE`)
Planner **không nhìn vào dữ liệu thật** lúc lập kế hoạch — nó chỉ nhìn vào **bảng thống kê `pg_stats`** (chứa tổng số dòng ước lượng, tỉ lệ `NULL`, giá trị phổ biến nhất `most_common_vals`, biểu đồ phân bố `histogram_bounds`).
- Nếu bạn vừa `INSERT` 500.000 dòng booking mới (hoặc chạy load test xong) mà `autovacuum` chưa kịp chạy `ANALYZE`:
  - `pg_stats` vẫn nghĩ bảng chỉ có **10 dòng**!
  - Planner chọn `Seq Scan` hoặc `Nested Loop` thay vì `Index Scan` / `Hash Join` → **SQL chậm khủng khiếp!**
- **Cách kiểm tra & sửa ngay:** So sánh `rows=` (ước lượng) với `actual rows=` (thực tế) trong `EXPLAIN ANALYZE`. Nếu lệch nhau **10 – 1.000 lần** → chạy ngay:
  ```sql
  ANALYZE booking;
  ```

---

# CHƯƠNG 2: Giải Phẫu `EXPLAIN`, `EXPLAIN ANALYZE` & `BUFFERS`

## 2.1 Phân biệt 4 biến thể lệnh `EXPLAIN`
| Lệnh | Có chạy thật SQL không? | Cho biết gì? | Rủi ro |
|---|---|---|---|
| `EXPLAIN <sql>` | ❌ Không | Chỉ hiện **dự đoán** (`cost`, `rows`, `width`) | An toàn 100%, chạy tức thì |
| `EXPLAIN ANALYZE <sql>` | ✅ **CÓ CHẠY THẬT!** | Hiện thêm `actual time`, `actual rows`, `loops`, `Planning/Execution Time` | ⚠️ **NGUY HIỂM với `UPDATE`/`DELETE`/`INSERT`!** Nó sửa thật DB! |
| `EXPLAIN (ANALYZE, BUFFERS) <sql>` ⭐ | ✅ Có chạy thật | Hiện thêm số trang 8 KB đọc từ **RAM (`shared hit`)** vs **Đĩa (`shared read`)** | **Chuẩn vàng khi tune SQL!** |
| `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` | ✅ Có chạy thật | Xuất JSON để dán vào công cụ vẽ đồ họa (`explain.dalibo.com` / `explain.depesz.com`) | Dễ soi Plan dài 50 dòng |

> ⚠️ **Quy tắc sống còn khi dùng `EXPLAIN ANALYZE` cho lệnh ghi (`INSERT` / `UPDATE` / `DELETE`):**
> Luôn bọc trong transaction rồi `ROLLBACK`:
> ```sql
> BEGIN;
> EXPLAIN (ANALYZE, BUFFERS)
> DELETE FROM outbox_event WHERE published_at < now() - interval '7 days';
> ROLLBACK;
> ```

## 2.2 Giải mã TỪNG CON SỐ trong 1 dòng `EXPLAIN (ANALYZE, BUFFERS)`
Xem 1 ví dụ Plan thực tế khi tìm booking của `user1` trên bảng có **500.000 dòng** (khi chưa tối ưu vs đã tối ưu):

```text
Limit  (cost=18245.10..18245.15 rows=20 width=184)
       (actual time=214.820..214.835 rows=20 loops=1)
  Buffers: shared hit=1204 read=9812
  ->  Sort  (cost=18245.10..18250.35 rows=2100 width=184)
            (actual time=214.818..214.825 rows=20 loops=1)
        Sort Key: created_at DESC
        Sort Method: top-N heapsort  Memory: 31kB
        Buffers: shared hit=1204 read=9812
        ->  Seq Scan on booking  (cost=0.00..18190.00 rows=2100 width=184)
                                 (actual time=0.045..212.410 rows=2050 loops=1)
              Filter: ((user_id)::text = 'user1'::text)
              Rows Removed by Filter: 497950
              Buffers: shared hit=1204 read=9812
Planning Time: 0.215 ms
Execution Time: 214.910 ms
```

### Quy tắc đọc Plan Tree (nhớ 6 điều này là đọc được 95% mọi Plan!):

1. **Đọc từ TRONG ra NGOÀI, từ DƯỚI lên TRÊN:**
   - Node thụt lề sâu nhất (`-> Seq Scan on booking`) chạy **trước**, đẩy 2.050 dòng lên cho `-> Sort`, rồi `Sort` đẩy 20 dòng đầu lên cho `Limit`.
2. **Đọc 2 cặp ngoặc trên mỗi Node:**
   - Ngoặc 1 *(Ước lượng của Planner)*: `(cost=0.00..18190.00 rows=2100 width=184)`
     - `0.00` = **Startup Cost** (chi phí trước khi trả ra được dòng đầu tiên).
     - `18190.00` = **Total Cost** (chi phí để trả hết tất cả các dòng).
     - `width=184` = kích thước trung bình 1 dòng kết quả là 184 bytes (nếu chỉ `SELECT id` thay vì `SELECT *`, `width` giảm còn `16` bytes → Sort tốn ít RAM hơn 10 lần!).
   - Ngoặc 2 *(Thực tế đo được)*: `(actual time=0.045..212.410 rows=2050 loops=1)`
     - `0.045` ms = thời gian lấy dòng đầu tiên.
     - `212.410` ms = thời gian hoàn thành **1 lần chạy (1 loop)** của node đó (đã bao gồm thời gian của các node con bên dưới!).
3. **Cái bẫy chết người mang tên `loops`!**
   - Khi thấy trong `Nested Loop`:
     `Index Scan ... (actual time=0.020..0.050 rows=3 loops=10000)`
   - Nhiều người nhìn `0.050 ms` tưởng siêu nhanh → **SAI TO!**
   - **Thời gian thực tế** = `actual time × loops` = `0.050 ms × 10.000 = 500 ms`!
   - **Tổng số dòng thực tế** = `rows × loops` = `3 × 10.000 = 30.000` dòng!
4. **Phân biệt `Index Cond` vs `Filter` + `Rows Removed by Filter`:**
   - **`Index Cond:`** điều kiện được lọc **trực tiếp ngay trên cây B-Tree Index** → siêu nhanh, không đọc dòng thừa!
   - **`Filter:`** PostgreSQL phải **đọc dòng từ bảng chính lên RAM rồi mới kiểm tra `if`** → dòng nào sai thì vứt đi (đếm vào **`Rows Removed by Filter`**)!
   - Trong ví dụ trên: `Rows Removed by Filter: 497950` → đọc 500.000 dòng chỉ để giữ lại 2.050 dòng (lãng phí **99.6% công sức**)!
5. **Đọc dòng `Buffers:` (Thước đo thật của I/O — quan trọng hơn cả `Execution Time`!):**
   - Mỗi Buffer (page) của PostgreSQL = **8 KB**.
   - `shared hit=1204`: tìm thấy 1.204 trang ngay trong RAM (`shared_buffers` của Postgres) → ~`9.6 MB` đọc RAM.
   - `shared read=9812`: không có trong RAM, phải đọc từ đĩa/OS cache → `9.812 × 8 KB ≈ 78.5 MB`!
   - **Tại sao `Buffers` đáng tin hơn `Execution Time`?** Vì lần 1 chạy mất `214 ms` (cold cache, `read=9812`), lần 2 bạn bấm chạy lại thấy chỉ còn `28 ms` (warm cache, `hit=11016`) rồi tưởng mình tối ưu xong — nhưng thực chất câu SQL vẫn đang **đọc lố 88 MB dữ liệu** cho mỗi user! Đưa lên production đông người dùng sẽ hết sạch RAM cache và chết ngay!
   - **Mục tiêu tối ưu thật:** giảm số lượng `Buffers` từ `11.016 pages` xuống còn **`10–30 pages`**!
6. **`Planning Time` vs `Execution Time`:**
   - `Planning Time` bình thường `< 1 ms`. Nếu cao bất thường (vài chục ms) thường do câu SQL `JOIN` 15 bảng hoặc bảng có hàng trăm partition.

---

# CHƯƠNG 3: 5 Kiểu Quét Dữ Liệu (Scan Nodes) Từ Nhanh → Chậm

Hãy hiểu rõ bản chất từng kiểu Scan để biết khi nào nên mừng và khi nào phải sửa ngay:

## 3.1 `Index Only Scan` ⚡ (Vua tốc độ)
- **Cách hoạt động:** Tất cả các cột có trong `SELECT` và `WHERE` đều **nằm gọn bên trong Index** (gọi là *Covering Index*). PostgreSQL **không cần nhảy xuống bảng chính (Heap)** để đọc thêm!
- **Ví dụ thật trong `booking-service`:**
  Xem `BookingRepository.java` dòng 31–38:
  ```sql
  SELECT b.id
    FROM booking b
   WHERE b.status = 'PENDING'
     AND b.expires_at < now()
   ORDER BY b.expires_at ASC
   LIMIT 100;
  ```
  - Nếu ta có Index:
    `CREATE INDEX idx_booking_pending_exp_cover ON booking (expires_at) INCLUDE (id) WHERE status = 'PENDING';`
  - PostgreSQL chỉ đọc duy nhất cây Index (có sẵn `expires_at` đã sắp xếp + `id` đính kèm qua **`INCLUDE`** — tính năng tuyệt vời từ PostgreSQL 11+!).
- **Lưu ý cực sâu (ghi điểm phỏng vấn!):** Trong `Index Only Scan`, bạn sẽ thấy dòng **`Heap Fetches: 0`** (tốt nhất!). Tại sao đôi khi `Index Only Scan` vẫn có `Heap Fetches > 0`?
  → Vì B-Tree Index trong PostgreSQL **không lưu thông tin MVCC (`xmin`/`xmax`)**! Để biết dòng đó đã commit và nhìn thấy được chưa, Postgres tra **Visibility Map (VM)** — trang nào được `VACUUM` đánh dấu *all-visible* thì `Heap Fetches = 0`, trang nào mới bị sửa chưa kịp `VACUUM` thì Postgres vẫn phải nhảy xuống bảng chính kiểm tra MVCC!

## 3.2 `Index Scan` ✅ (Chuẩn mực cho OLTP)
- **Cách hoạt động:**
  1. Tìm các khóa thỏa mãn trên cây B-Tree (rất nhanh, `O(log n)`).
  2. Lấy địa chỉ vật lý `ctid` (số trang, số dòng) rồi nhảy xuống bảng chính (**Heap**) đọc đủ các cột cần `SELECT`.
- **Điểm cộng cực lớn — Khử luôn bước `Sort`!**
  Xem `booking-service/V1__init.sql` dòng 23:
  ```sql
  CREATE INDEX idx_booking_user_created ON booking (user_id, created_at DESC);
  ```
  Khi chạy `BookingRepository.findByUserIdOrderByCreatedAtDesc("user1")`:
  - Trong cây Index, các booking của `user1` đã được **sắp xếp sẵn theo `created_at DESC`**!
  - Planner chọn `Index Scan using idx_booking_user_created` → **KHÔNG CẦN NODE `Sort`**, nếu có thêm `LIMIT 20` thì đọc đúng 20 dòng đầu là dừng ngay lập tức (`Execution Time < 0.2 ms`, `Buffers: shared hit=5`)!

## 3.3 `Bitmap Index Scan` + `Bitmap Heap Scan` 🟡 (Chiến lược trung gian thông minh)
- **Tình huống:** Câu SQL khớp khoảng **500 – 10.000 dòng** (VD: lấy toàn bộ booking trong 1 ngày).
- **Nếu dùng `Index Scan` thuần:** Nhảy lung tung (random I/O) xuống bảng chính 5.000 lần, có khi đọc đi đọc lại cùng 1 trang 8 KB nhiều lần → chậm!
- **Cách `Bitmap` làm (2 bước):**
  1. **`Bitmap Index Scan`:** Quét Index trước, đánh dấu vào 1 mảng bit trong RAM xem **những trang đĩa nào** chứa dòng khớp điều kiện (còn có thể **kết hợp 2 Index khác nhau** bằng `BitmapAnd` / `BitmapOr`!).
  2. **`Bitmap Heap Scan`:** Sắp xếp số trang theo thứ tự tăng dần rồi **đọc tuần tự từng trang một** (mỗi trang chỉ đọc đúng 1 lần!).
- **Cảnh báo cần để ý:** Nếu thấy dòng **`Heap Blocks: exact=200 lossy=1500`** → nghĩa là RAM `work_mem` không đủ giữ từng dòng nên Postgres phải đánh dấu ở mức "cả trang" (`lossy`) và phải chạy **`Recheck Cond`** lọc lại toàn bộ các dòng trên trang đó! (Cách sửa: tăng `work_mem` hoặc thu hẹp kết quả bằng Composite Index tốt hơn).

## 3.4 `Seq Scan` (Sequential Scan) 🔴 (Đọc toàn bộ bảng)
- **Cách hoạt động:** Đọc từ trang đầu đến trang cuối của bảng.
- **Khi nào bình thường?** Bảng nhỏ (< vài nghìn dòng), hoặc query thực sự cần lấy > 20–30% số dòng trong bảng (VD `BookingRepository.countGroupedByStatus()` đếm toàn bộ bảng).
- **Khi nào báo động đỏ?** Bảng lớn (hàng trăm nghìn/triệu dòng), chỉ lấy 1–50 dòng mà bị `Seq Scan` kèm `Rows Removed by Filter` cực lớn!

## 3.5 `Parallel Seq Scan` / `Parallel Index Scan`
- Khi bảng rất lớn, PostgreSQL tự bật thêm `Workers Planned: 2` (`Gather` node) để nhiều nhân CPU cùng quét song song. Nhưng đừng ỷ lại vào Parallel Scan cho API người dùng cuối (OLTP) — nó vẫn đốt CPU và I/O rất mạnh; API OLTP luôn phải chạy bằng Index (`< 10 ms`)!

---

# CHƯƠNG 4: 3 Thuật Toán `JOIN` & Chi Phí `Sort` / `work_mem`

## 4.1 3 kiểu `JOIN` trong `EXPLAIN ANALYZE`

```text
1. Nested Loop Join (2 vòng for lồng nhau):
   for rowA in OuterTable:            // VD: 5 suất chiếu của phim Mai
       lookup rowB in InnerTable      // Tra Index hall_pkey (O(log n))
   => SIÊU NHANH khi OuterTable ít dòng & InnerTable có Index trên cột JOIN!
   => THẢM HỌA nếu OuterTable có 100.000 dòng & InnerTable KHÔNG có Index (O(N * M))!

2. Hash Join:
   Bước 1: Đọc bảng NHỎ hơn -> xây Hash Table trong RAM (work_mem)
   Bước 2: Quét bảng LỚN hơn -> dò trong Hash Table (O(1))
   => RẤT NHANH khi JOIN 2 bảng vừa/lớn bằng dấu "=" (equi-join) mà không cần Index!
   => Nhược điểm: phải đọc hết bảng nhỏ xây Hash trước (Startup Cost cao). Nếu tràn work_mem
      sẽ thấy "Batches: 4" (tràn ra ổ đĩa tạm -> chậm đi nhiều!).

3. Merge Join:
   Cả 2 bảng đã được sắp xếp theo khóa JOIN (qua Index hoặc Sort) -> 2 con trỏ chạy song song (O(N + M))
   => Tốt cho bảng cực lớn khi cả 2 đầu đã có Index sắp sẵn (hoặc kết quả cần ORDER BY khóa JOIN).
```

## 4.2 Soi dòng `Sort Method:` — Bẫy **Spill to Disk (Tràn ra ổ đĩa)**!
Trong `EXPLAIN ANALYZE`, mỗi khi thấy node `Sort`, hãy nhìn ngay dòng **`Sort Method`**:
- **`top-N heapsort  Memory: 31kB`** ✅: Siêu nhanh! Có `ORDER BY ... LIMIT 20`, Postgres chỉ cần giữ đúng 20 phần tử lớn nhất trong RAM (31 KB) thay vì sort cả 100.000 dòng!
- **`quicksort  Memory: 1200kB`** 🟡: Vẫn chạy trong RAM (`work_mem`, mặc định chỉ **4 MB**!), chấp nhận được.
- **`external merge  Disk: 48200kB`** 🔴 **BÁO ĐỘNG ĐỎ!** Dữ liệu cần sort vượt quá `work_mem` (4 MB) → PostgreSQL phải **ghi 48 MB file tạm ra ổ đĩa SSD rồi gộp lại** → chậm gấp **10 – 50 lần**!
  - **Cách sửa:** (1) Đánh Index khớp chiều `ORDER BY` để bỏ hẳn bước `Sort`, (2) giảm cột `SELECT` để giảm `width`, hoặc (3) tăng `work_mem` hợp lý (cẩn thận: `work_mem` cấp cho **mỗi node Sort/Hash của mỗi connection**, nên đừng set quá to kẻo OOM!).

---

# CHƯƠNG 5: Mổ Xẻ Thực Chiến 6 Câu SQL & Index Thật Ngay Trong Repo `cinema-booking` ⭐

Đây là phần cực kỳ đắt giá để bạn tự kiểm chứng trên code thật (và mang đi kể lúc phỏng vấn như một người biết *tự review & tối ưu hệ thống mình xây*!).

## Case 1 (Thiết kế CHUẨN ✅): `BookingRepository.findByUserIdOrderByCreatedAtDesc`
- **Code** (`BookingRepository.java:27`):
  ```java
  @EntityGraph(attributePaths = "seats")
  List<Booking> findByUserIdOrderByCreatedAtDesc(String userId);
  ```
- **Index** (`booking-service/V1__init.sql:23`):
  ```sql
  CREATE INDEX idx_booking_user_created ON booking (user_id, created_at DESC);
  ```
- **Phân tích Plan:**
  - `WHERE b.user_id = $1` (Equality `=`) đứng đầu, `ORDER BY b.created_at DESC` đứng thứ hai **khớp cả chiều `DESC`**!
  - PostgreSQL dùng **`Index Scan using idx_booking_user_created`** → không cần `Sort`, kết hợp `Nested Loop` sang `booking_seat` bằng `uq_booking_seat_booking_code` → siêu nhanh (`< 1 ms`)!

## Case 2 (Thiết kế CHUẨN ✅): `BookingRepository.findExpiredPendingIds` & `OutboxRelay`
- **Code** (`BookingRepository.java:31-38`):
  ```sql
  SELECT b.id FROM booking b
   WHERE b.status = 'PENDING' AND b.expires_at < :now
   ORDER BY b.expires_at ASC
   LIMIT 100;
  ```
- **Index** (`booking-service/V1__init.sql:24`):
  ```sql
  CREATE INDEX idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING';
  ```
- **Phân tích Plan:**
  - Trong bảng `booking` 5 triệu dòng, 99.9% là `CONFIRMED` / `EXPIRED` / `CANCELLED`, chỉ có ~200 dòng đang `PENDING`!
  - Nhờ **Partial Index** `WHERE status = 'PENDING'`, kích thước cây Index chỉ bằng **0.01% bảng gốc**!
  - *(Mẹo nâng cao: thậm chí cột `status` bên trong `(status, expires_at)` có thể rút gọn thành `(expires_at) INCLUDE (id) WHERE status = 'PENDING'` để đạt hẳn **`Index Only Scan`**!)*

## Case 3 (PHÁT HIỆN BUG TỐI ƯU #1 — Redundant Indexes 🔍): Bảng `sold_seat` & `booking_seat`
Nhìn kỹ `booking-service/V1__init.sql` dòng 33–48:
```sql
-- Bảng booking_seat:
CONSTRAINT uq_booking_seat_booking_code UNIQUE (booking_id, seat_code)  -- Đã tạo B-Tree (booking_id, seat_code)!
CREATE INDEX idx_booking_seat_booking_id ON booking_seat (booking_id);  -- 🔴 DƯ THỪA!

-- Bảng sold_seat:
CONSTRAINT uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)   -- Đã tạo B-Tree (showtime_id, seat_code)!
CREATE INDEX idx_sold_seat_showtime ON sold_seat (showtime_id);         -- 🔴 DƯ THỪA!
```
- **Tại sao dư thừa?** Theo quy tắc **Leftmost Prefix**, Unique Index `(showtime_id, seat_code)` **đã phục vụ hoàn hảo** cho mọi truy vấn `WHERE showtime_id = ?` (và thậm chí còn giúp `SELECT seat_code FROM sold_seat WHERE showtime_id = ?` đạt **`Index Only Scan`**!).
- **Tác hại của Index dư thừa:** Mỗi lần bán vé (`INSERT INTO sold_seat`), PostgreSQL phải cập nhật **2 cây B-Tree giống hệt nhau** thay vì 1 → tốn gấp đôi ghi đĩa WAL, tốn thêm RAM cache, chậm tốc độ chốt đơn lúc cao điểm!
- **Cách kiểm tra trên Production:** Chạy query tìm index không dùng hoặc trùng lặp qua view **`pg_stat_user_indexes`** (`idx_scan = 0`).

## Case 4 (PHÁT HIỆN BUG TỐI ƯU #2 — Hàm `LOWER()` phá vỡ Index 🔍): `MovieRepository.withFilters`
Nhìn kỹ `MovieRepository.java` dòng 41 & `movie-service/V1__init.sql` dòng 32:
```sql
-- Index hiện tại:
CREATE INDEX idx_movie_genre_genre ON movie_genre (genre);
```
```java
// Query sinh ra từ Specification:
predicates.add(cb.equal(cb.lower(genreJoin), genre.trim().toLowerCase()));
// SQL thật: WHERE LOWER(mg.genre) = 'hành động'
```
- **Vấn đề:** Bọc hàm **`LOWER(...)`** quanh cột `genre` làm **B-Tree Index `idx_movie_genre_genre` bị VÔ HIỆU HÓA HOÀN TOÀN** (Postgres không biết `LOWER(genre)` sắp thứ tự thế nào so với `genre` gốc → phải `Seq Scan`)!
- **Cách sửa chuẩn trên PostgreSQL — Expression Index (Functional Index):**
  ```sql
  CREATE INDEX idx_movie_genre_lower ON movie_genre (LOWER(genre));
  ```
  Hoặc chuẩn hóa dữ liệu lưu luôn dạng đồng nhất (hoặc dùng kiểu `CITEXT` của PostgreSQL) khi ghi vào DB!

## Case 5 (PHÁT HIỆN BUG TỐI ƯU #3 — `Seq Scan` trên Admin & Stats 🔍): `BookingRepository`
Nhìn kỹ 2 hàm trong `BookingRepository.java`:
1. `Page<Booking> findByStatus(BookingStatus status, Pageable pageable)` (dòng 29):
   - Bảng `booking` chỉ có Partial Index `WHERE status = 'PENDING'`.
   - Khi Admin mở Dashboard lọc `status = 'CONFIRMED'` hoặc `'CANCELLED'` → **Partial Index KHÔNG khớp điều kiện `WHERE`** → PostgreSQL buộc phải **`Seq Scan`** toàn bộ bảng `booking`!
   - *(Cách sửa nếu bảng booking lớn: thêm `CREATE INDEX idx_booking_status_created ON booking (status, created_at DESC);`)*
2. `sumConfirmedRevenue()` & `countGroupedByStatus()` (dòng 40–51):
   - Trên bảng vài nghìn dòng thì chạy mất 2ms. Nhưng khi hệ thống lên **10 triệu đơn**, mỗi lần Admin F5 trang Stats chạy `SELECT SUM(total_amount) ...` sẽ quét toàn bộ 10 triệu dòng (mất vài giây, đốt CPU)!
   - **Cách thiết kế scale lớn:** Không `SUM()` trực tiếp trên bảng giao dịch nóng mỗi lần F5 — dùng **Redis Cache ngắn (30–60s)**, hoặc bảng tổng hợp **`daily_revenue_stats`** cập nhật theo sự kiện Kafka (CQRS / Read Model), hoặc **Materialized View** (`REFRESH MATERIALIZED VIEW CONCURRENTLY`)!

## Case 6 (Vì sao cần Elasticsearch): `MovieRepository.searchByKeyword`
Nhìn `MovieRepository.java` dòng 19–30:
```sql
SELECT DISTINCT m.* FROM movie m
LEFT JOIN movie_genre g ON ...
LEFT JOIN movie_cast c ON ...
WHERE LOWER(m.title) LIKE '%mai%'
   OR LOWER(m.description) LIKE '%mai%'
   OR LOWER(m.director) LIKE '%mai%'
   OR LOWER(g.genre) LIKE '%mai%'
   OR LOWER(c.actor_name) LIKE '%mai%'
ORDER BY m.release_date DESC, m.id ASC;
```
- **3 lý do câu SQL này chỉ dùng làm fallback khi tắt Elasticsearch (không thể dùng cho hàng triệu bản ghi):**
  1. `LIKE '%mai%'` (wildcard `%` ở đầu) → **B-Tree Index bó tay 100%**.
  2. 5 điều kiện nối bằng **`OR`** trên 3 bảng khác nhau → buộc phải quét hết tất cả rồi `DISTINCT` + `Sort`.
  3. 2 `LEFT JOIN` nhân chéo số dòng (1 phim có 3 thể loại × 5 diễn viên = 15 dòng trung gian trước khi `DISTINCT`!).
- **Nếu bắt buộc phải tối ưu tìm text ngay trên PostgreSQL (không có ES):** Dùng extension **`pg_trgm`** + **GIN Index** (`CREATE INDEX idx_movie_title_trgm ON movie USING gin (title gin_trgm_ops);`) hoặc PostgreSQL **Full-Text Search** (`tsvector` + `GIN`).

---

# CHƯƠNG 6: Bẫy Deep Pagination — `OFFSET` vs Keyset (Cursor) Pagination ⭐

Đây là một trong những câu hỏi SQL thực chiến **hay bị hỏi nhất** cho Backend 2 năm!

## 6.1 Tại sao `OFFSET 100000 LIMIT 20` là sát thủ hiệu năng?
Khi Admin bấm tới **trang 5.001** trên API `GET /api/bookings?page=5000&size=20`:
```sql
SELECT * FROM booking ORDER BY created_at DESC LIMIT 20 OFFSET 100000;
```
**Bên trong PostgreSQL làm gì?**
- PostgreSQL **KHÔNG thể nhảy cóc** tới dòng thứ 100.001!
- Nó bắt buộc phải **đọc, sắp xếp và đếm đủ 100.020 dòng**, sau đó **vứt bỏ 100.000 dòng đầu tiên**, chỉ trả lại đúng 20 dòng cuối!
- Hệ quả:
  - Trang 1 (`OFFSET 0`): `0.2 ms` (`Buffers: 5`)
  - Trang 5.000 (`OFFSET 100000`): `350 ms` (`Buffers: 18.000`)
  - Trang 50.000 (`OFFSET 1000000`): **`4.500 ms` — sập DB nếu bị bot crawl!**
- **Chưa hết — còn lỗi nghiệp vụ (Data Drift):** Đang xem trang 1, có 2 booking mới vừa được tạo → bạn bấm trang 2 → **2 booking cuối trang 1 bị đẩy sang xuất hiện lặp lại ở đầu trang 2!**

## 6.2 Giải pháp: Keyset Pagination (Cursor / Seek Pagination)
Thay vì gửi `?page=5000`, client gửi lại **mốc của dòng cuối cùng ở trang trước** (`cursor = (lastCreatedAt, lastId)`):

```sql
-- Cần Index: CREATE INDEX idx_booking_created_id ON booking (created_at DESC, id DESC);
SELECT *
  FROM booking
 WHERE (created_at, id) < ('2026-12-21T10:00:00Z', '9a5c5680-6941-4a41-9486-cb856ee678f8')
 ORDER BY created_at DESC, id DESC
 LIMIT 20;
```
*(Tại sao phải cặp `(created_at, id)` chứ không chỉ `created_at`? Vì 2 booking có thể tạo cùng 1 micro-giây → `id` làm khóa phụ phá vỡ hòa, đảm bảo không bao giờ bỏ sót dòng!)*

| Tiêu chí | `OFFSET / LIMIT` | **Keyset / Cursor Pagination** |
|---|---|---|
| Độ phức tạp trang sâu | `O(OFFSET + LIMIT)` — càng sâu càng chậm | **`O(log N + LIMIT)` — trang 1 hay trang 50.000 đều `< 1 ms`!** |
| Bị lặp/sót dòng khi có data mới | ❌ Có | ✅ Không |
| Nhảy thẳng tới trang 37 tùy ý | ✅ Được | ❌ Chỉ Next / Previous (hợp Infinite Scroll, Feed, Lịch sử giao dịch) |
| Bỏ luôn câu `SELECT COUNT(*)` chậm chạp | ❌ `Page<T>` luôn bắn thêm `COUNT(*)` | ✅ Lấy `LIMIT + 1` dòng (VD `21`) để biết `hasNext` mà **không cần `COUNT(*)`!** |

> 💡 **Mẹo Spring Data JPA:** Nếu không cần hiện tổng số trang (`totalPages`), hãy đổi kiểu trả về Repository từ `Page<Booking>` sang **`Slice<Booking>`** — Spring tự bỏ câu `SELECT COUNT(*)` nặng nề và dùng kỹ thuật `LIMIT + 1` ngay lập tức!

---

# CHƯƠNG 7: Quy Trình 5 Bước Điều Tra SQL Chậm 5 Giây Trên Production

Khi interviewer hỏi: **"Hệ thống production của em có API bỗng chạy mất 5 giây, em điều tra và tối ưu theo quy trình nào?"** — hãy trả lời đúng 5 bước sau:

### Bước 1: Khoanh vùng nút cổ chai (Không đoán mò!)
- Mở **Grafana Tempo** (Distributed Tracing) tìm trace của request chậm 5 giây: xem 5 giây đó tốn ở `api-gateway`, gRPC `cinema-service`, Redis, hay **span PostgreSQL**?
- Kiểm tra trên **Grafana (`Cinema Overview`)**: **HikariCP pending connections** có đang tăng vọt không (đang chờ connection hay đang chạy query chậm)?

### Bước 2: Tìm đúng câu SQL thủ phạm trên PostgreSQL
Bật sẵn extension **`pg_stat_statements`** (chuẩn production, overhead cực thấp) và truy vấn Top 5 câu SQL ngốn thời gian nhất:
```sql
SELECT calls,
       round(total_exec_time::numeric, 2) AS total_ms,
       round(mean_exec_time::numeric, 2)  AS avg_ms,
       rows,
       left(query, 120) AS query_snippet
  FROM pg_stat_statements
 ORDER BY total_exec_time DESC
 LIMIT 5;
```
*(Kết hợp `log_min_duration_statement = 500` trong `postgresql.conf` hoặc `auto_explain` để tự động log mọi câu SQL chạy > 500ms kèm Plan thật lúc xảy ra sự cố!)*

### Bước 3: Kiểm tra Lock & N+1 trước khi đụng vào Index
- Kiểm tra câu SQL chậm do **chạy nặng** hay do **đứng chờ Lock** từ transaction khác:
  ```sql
  SELECT pid, state, wait_event_type, wait_event, now() - query_start AS duration, query
    FROM pg_stat_activity
   WHERE state != 'idle'
   ORDER BY duration DESC;
  ```
  Nếu `wait_event_type = 'Lock'` → đang bị transaction khác giữ khóa quá lâu (xem Ngày 10!), đánh thêm Index cũng không cứu được!
- Nếu thấy `calls` tăng gấp 100 lần số request API → đích thị **lỗi N+1 Query** từ Hibernate (xem Ngày 2 Phần 2!).

### Bước 4: Mổ xẻ bằng `EXPLAIN (ANALYZE, BUFFERS)` & Áp dụng đúng thuốc
- Chạy trên bản sao Staging (hoặc Read Replica có lượng dữ liệu tương đương Production — **tránh chạy test query nặng trên Primary đang tải cao**!).
- Đọc 4 dấu hiệu: `Seq Scan` trên bảng lớn, `Rows Removed by Filter` cao, `Sort Method: external merge Disk`, `rows` ước lượng lệch xa `actual rows`, `Buffers` quá cao.
- Áp dụng đúng thuốc:
  1. Bảng thống kê cũ → `ANALYZE`
  2. Thiếu Index → đánh Composite / Partial / Expression / Covering Index bằng **`CREATE INDEX CONCURRENTLY`** (không khóa ghi bảng production!)
  3. Phá Index do hàm / ép kiểu / `LIKE '%...'` → viết lại điều kiện `WHERE` hoặc chuyển sang Elasticsearch
  4. `OFFSET` sâu → đổi sang Keyset Pagination / `Slice<T>`
  5. Query thống kê `SUM`/`COUNT` nặng → cache Redis / bảng tổng hợp Read Model

### Bước 5: Đo lại & Chứng minh bằng số liệu
- So sánh `Buffers` và `Execution Time` trước vs sau khi tối ưu (VD: `Buffers: 11.016 → 8`, `Execution Time: 214 ms → 0.18 ms`).
- Chạy lại **k6** (`load-test/browse.js`) kiểm tra p95 latency và theo dõi Grafana sau khi deploy.

---

# CHƯƠNG 8: 5 Bài Tập Đọc `EXPLAIN ANALYZE` Bắt Bệnh (Có Đáp Án Ẩn)

Hãy tự đọc kỹ từng đoạn `EXPLAIN` dưới đây, đoán nguyên nhân & cách sửa rồi mới bấm mở đáp án!

## Bài tập 1: Tại sao đã có Index trên `start_time` mà vẫn `Seq Scan`?
```sql
-- Bảng showtime có 800.000 dòng, đã có: CREATE INDEX idx_showtime_start ON showtime (start_time);
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM showtime WHERE DATE(start_time AT TIME ZONE 'Asia/Ho_Chi_Minh') = '2026-12-21';
```
```text
Seq Scan on showtime  (actual time=1.20..342.50 rows=120 loops=1)
  Filter: (date(timezone('Asia/Ho_Chi_Minh'::text, start_time)) = '2026-12-21'::date)
  Rows Removed by Filter: 799880
  Buffers: shared hit=450 read=14200
Execution Time: 342.65 ms
```
**Câu hỏi:** Tại sao `idx_showtime_start` không được dùng? Viết lại câu SQL thế nào để nó chạy `< 1 ms`?

<details>
<summary>👉 Xem đáp án Bài tập 1</summary>

- **Nguyên nhân:** Cột `start_time` bị bọc bởi hàm `DATE(... AT TIME ZONE ...)` nên PostgreSQL không thể tra trực tiếp trên cây B-Tree của `start_time` (non-SARGable predicate) → phải quét 800.000 dòng (`Rows Removed by Filter: 799880`).
- **Cách sửa chuẩn** (giống hệt `ShowtimeService` + `ShowtimeRepository.withFilters` trong `cinema-service`!): tính sẵn mốc đầu ngày & cuối ngày của `Asia/Ho_Chi_Minh` sang UTC ở tầng Java rồi dùng so sánh khoảng:
  ```sql
  SELECT * FROM showtime
   WHERE start_time >= '2026-12-20T17:00:00Z'
     AND start_time <  '2026-12-21T17:00:00Z';
  ```
  → PostgreSQL lập tức dùng `Index Scan using idx_showtime_start`, đọc đúng ~120 dòng (`< 0.5 ms`)!
</details>

---

## Bài tập 2: Nhìn con số nhỏ mà lại chậm — Bẫy gì đang xảy ra?
```text
Nested Loop  (actual time=0.08..1420.50 rows=15000 loops=1)
  ->  Index Scan using idx_booking_showtime on booking
        (actual time=0.04..12.30 rows=5000 loops=1)
        Index Cond: (showtime_id = 42)
  ->  Seq Scan on booking_seat
        (actual time=0.01..0.28 rows=3 loops=5000)
        Filter: (booking_id = booking.id)
        Rows Removed by Filter: 14997
Execution Time: 1425.10 ms
```
**Câu hỏi:** Tại sao dòng `Seq Scan on booking_seat` chỉ ghi `0.28 ms` nhưng tổng thời gian lại vọt lên `1.425 ms`? Cách sửa là gì?

<details>
<summary>👉 Xem đáp án Bài tập 2</summary>

- **Nguyên nhân:** Bẫy **`loops=5000`**! `booking_seat` đang thiếu Index trên cột khóa ngoại `booking_id` (PostgreSQL **KHÔNG** tự tạo Index cho cột `FOREIGN KEY`!).
  - Với mỗi dòng trong 5.000 booking ở vòng ngoài, Postgres chạy **1 lần `Seq Scan` toàn bảng `booking_seat`** (`0.28 ms × 5.000 loops ≈ 1.400 ms`)!
- **Cách sửa:** Tạo Index trên cột khóa ngoại `booking_seat(booking_id)` (hoặc dùng `UNIQUE(booking_id, seat_code)` như trong `booking-service/V1__init.sql`). Khi đó `Seq Scan` đổi thành `Index Scan` (`0.005 ms × 5000 ≈ 25 ms`, hoặc Planner đổi sang `Hash Join` còn nhanh hơn nữa!).
</details>

---

## Bài tập 3: Đã dùng `Index Scan` nhưng sao vẫn tốn 600ms?
```text
Limit  (actual time=598.10..598.15 rows=20 loops=1)
  ->  Sort  (actual time=598.08..598.12 rows=20 loops=1)
        Sort Key: created_at DESC
        Sort Method: external merge  Disk: 18432kB
        ->  Index Scan using idx_booking_status on booking
              (actual time=0.08..410.20 rows=120000 loops=1)
              Index Cond: ((status)::text = 'CONFIRMED'::text)
              Buffers: shared hit=3200 read=48500
Execution Time: 601.40 ms
```
**Câu hỏi:** Chỉ ra **2 vấn đề** trong Plan trên và cách tạo **1 Index duy nhất** giải quyết triệt để cả hai?

<details>
<summary>👉 Xem đáp án Bài tập 3</summary>

- **2 vấn đề:**
  1. Index hiện tại chỉ có 1 cột `(status)` → khớp 120.000 dòng `CONFIRMED`, phải nhảy xuống Heap đọc 120.000 dòng (`read=48500` trang ≈ 388 MB!).
  2. Vì Index không sắp theo `created_at DESC`, Postgres phải chạy `Sort` 120.000 dòng → tràn `work_mem` ra đĩa (**`Sort Method: external merge Disk: 18432kB`**)!
- **Cách sửa — 1 Composite Index duy nhất:**
  ```sql
  CREATE INDEX CONCURRENTLY idx_booking_status_created
      ON booking (status, created_at DESC);
  ```
  → Postgres chỉ cần đọc đúng **20 dòng đầu tiên** từ Index (đã xếp sẵn `created_at DESC`) rồi dừng ngay tại `Limit`! Bỏ hẳn bước `Sort`, không tràn đĩa, thời gian tụt từ `601 ms` xuống **`< 0.3 ms`**!
</details>

---

## Bài tập 4: Chuyện gì bất thường giữa `rows` và `actual rows`?
```text
Hash Join  (cost=15.00..2500.00 rows=5 width=200)
           (actual time=12.40..890.20 rows=185000 loops=1)
  Hash Cond: (p.booking_id = b.id)
  ->  Seq Scan on payment p  (cost=0.00..1800.00 rows=100000 width=100)
                             (actual time=0.02..45.10 rows=200000 loops=1)
  ->  Hash  (cost=14.90..14.90 rows=5 width=100)
            (actual time=12.10..12.10 rows=185000 loops=1)
        Buckets: 1024 (originally 1024)  Batches: 64 (originally 1)  Memory Usage: 4097kB
        ->  Index Scan on booking b  (cost=0.00..14.90 rows=5 width=100)
                                     (actual time=0.05..68.40 rows=185000 loops=1)
```
**Câu hỏi:** Nhìn thấy gì bất thường ở node `Hash` và `Index Scan on booking b`? Cần làm gì đầu tiên?

<details>
<summary>👉 Xem đáp án Bài tập 4</summary>

- **Bất thường cực rõ:**
  1. Planner đoán `booking` chỉ trả về **`rows=5`**, nhưng thực tế trả về **`actual rows=185000`** (sai lệch **37.000 lần**!).
  2. Vì tưởng chỉ có 5 dòng, Postgres chỉ cấp Hash table siêu nhỏ (`originally 1024 buckets, 1 batch`) → lúc chạy thật nhồi 185.000 dòng vào khiến nó phải chia thành **`Batches: 64` (tràn 64 batch ra đĩa tạm!)** làm query chậm tới `890 ms`!
- **Việc cần làm đầu tiên:** Chạy `ANALYZE booking; ANALYZE payment;` để cập nhật lại thống kê `pg_stats` (và kiểm tra xem `autovacuum` có đang bị tắt hay chạy quá chậm trên bảng `booking` không!). Nếu lệch do tương quan giữa 2 cột (VD `cinema_id` và `hall_id`), tạo thêm Extended Statistics (`CREATE STATISTICS`).
</details>

---

## Bài tập 5: `Index Only Scan` nhưng vẫn chậm — tại sao?
```text
Index Only Scan using idx_booking_pending_exp on booking
  (actual time=0.12..95.40 rows=8000 loops=1)
  Index Cond: (expires_at < now())
  Heap Fetches: 7950
  Buffers: shared hit=120 read=6400
```
**Câu hỏi:** Đã là `Index Only Scan`, tại sao vẫn có `Heap Fetches: 7950` và phải đọc 6.400 trang đĩa?

<details>
<summary>👉 Xem đáp án Bài tập 5</summary>

- **Nguyên nhân:** `Heap Fetches: 7950` / `8000` nghĩa là hầu hết các trang của bảng `booking` chưa được đánh dấu *all-visible* trong **Visibility Map** vì bảng bị `INSERT`/`UPDATE` liên tục mà **`VACUUM` (`autovacuum`) chưa chạy kịp**!
- Nên dù mang danh `Index Only Scan`, PostgreSQL vẫn phải nhảy xuống bảng chính (Heap) kiểm tra MVCC `xmin`/`xmax` cho 7.950 dòng!
- **Cách sửa:** Chạy `VACUUM booking;` và tinh chỉnh tham số `autovacuum_vacuum_scale_factor` nhỏ hơn (VD `0.02` thay vì mặc định `0.2`) riêng cho các bảng ghi/sửa nóng như `booking` và `outbox_event`!
</details>

---

# CHƯƠNG 9: 12 Câu Hỏi Phỏng Vấn Chuyên Sâu Chốt Ngày 9

1. **PostgreSQL có tự động tạo Index cho cột `FOREIGN KEY` không?**
   - **Đáp:** **KHÔNG!** PostgreSQL chỉ tự tạo Index cho `PRIMARY KEY` và `UNIQUE`. Mọi cột khóa ngoại (`hall_id`, `cinema_id`, `booking_id`) bạn phải **tự tạo Index thủ công** (như trong `V1__init.sql` của `cinema-service` & `booking-service`), nếu không khi `JOIN` hoặc `DELETE` ở bảng cha sẽ bị `Seq Scan` toàn bảng con!
2. **Làm sao biết 1 Index có đang bị dư thừa hoặc không ai dùng trên PostgreSQL?**
   - **Đáp:** Truy vấn view `pg_stat_user_indexes` xem `idx_scan = 0` trong thời gian dài (cẩn thận không xóa nhầm Unique Index dùng để ép ràng buộc dữ liệu!) và kiểm tra xem có Index 1 cột `(A)` bị trùng prefix với Composite Index `(A, B)` không (như Case 3 ở trên).
3. **`EXPLAIN` và `EXPLAIN ANALYZE` khác nhau gì? Có rủi ro gì khi chạy `EXPLAIN ANALYZE` trên Production?**
   - **Đáp:** `EXPLAIN` chỉ ước lượng, không chạy thật; `EXPLAIN ANALYZE` **thực thi thật** câu SQL (nếu là `UPDATE`/`DELETE` sẽ sửa dữ liệu thật trừ khi bọc `BEGIN; ... ROLLBACK;`, và nếu là `SELECT` nặng có thể ngốn CPU/I/O của DB production).
4. **Tại sao nhìn `Buffers: shared hit / read` lại quan trọng hơn chỉ nhìn `Execution Time`?**
   - **Đáp:** `Execution Time` dễ đánh lừa do OS/Postgres RAM Cache (chạy lần 2 nhanh giả tạo). `Buffers` đo chính xác lượng dữ liệu 8 KB thực sự bị đọc — tối ưu giảm số `Buffers` mới là tối ưu bền vững khi tải tăng.
5. **Tại sao đôi khi bảng đã có Index mà PostgreSQL vẫn chọn `Seq Scan`?**
   - **Đáp:** 6 lý do: (1) bảng nhỏ (vài trăm dòng) đọc tuần tự rẻ hơn, (2) lọc ra > 20–30% bảng, (3) bọc hàm quanh cột (`LOWER()`, `DATE()`), (4) `LIKE '%abc%'`, (5) vi phạm Leftmost Prefix / ép kiểu ngầm, (6) thống kê `pg_stats` bị cũ chưa `ANALYZE`.
6. **`Bitmap Heap Scan` là gì? Khác gì `Index Scan`?**
   - **Đáp:** `Index Scan` nhảy trực tiếp xuống Heap cho từng dòng tìm thấy (tốt khi ít dòng). `Bitmap Heap Scan` quét Index gom danh sách các trang đĩa vào bitmap trước rồi đọc tuần tự từng trang (tốt khi số dòng trung bình và cho phép gộp nhiều Index bằng `BitmapAnd`/`BitmapOr`).
7. **`Index Only Scan` và mệnh đề `INCLUDE` trong PostgreSQL hoạt động ra sao?**
   - **Đáp:** `INCLUDE (col)` đính thêm cột phụ vào nút lá của B-Tree (không dùng để sắp xếp/tìm kiếm) để biến câu query thành Covering Index → đạt `Index Only Scan` (không cần nhảy xuống bảng chính nếu Visibility Map đã sạch nhờ `VACUUM`).
8. **Giải thích bẫy `OFFSET 100000 LIMIT 20` và cách thay thế bằng Keyset Pagination?**
   - **Đáp:** `OFFSET` vẫn phải đọc & vứt bỏ 100.000 dòng đầu (`O(N)`) và dễ bị lặp/sót dữ liệu khi có dòng mới chèn vào. Keyset Pagination lọc `WHERE (created_at, id) < (:lastTime, :lastId) LIMIT 20` đi thẳng bằng Index `O(log N)` — trang 1 hay trang 10.000 đều nhanh như nhau.
9. **Trong Spring Data JPA, `Page<T>` và `Slice<T>` khác nhau gì về mặt SQL?**
   - **Đáp:** `Page<T>` bắn **2 câu SQL** (1 câu lấy dữ liệu + 1 câu `SELECT COUNT(*)` rất nặng trên bảng triệu dòng để tính `totalElements`/`totalPages`). `Slice<T>` chỉ bắn **1 câu SQL** với `LIMIT (size + 1)` để kiểm tra `hasNext()` → nhanh hơn hẳn cho infinite scroll!
10. **Khi nào thấy `Sort Method: external merge Disk` và sửa thế nào?**
    - **Đáp:** Khi dữ liệu cần `ORDER BY` vượt quá `work_mem` nên Postgres phải ghi file tạm ra ổ đĩa. Sửa bằng cách tạo Index đúng chiều `ORDER BY` (bỏ hẳn bước `Sort`), giảm cột `SELECT`, hoặc tăng `work_mem` hợp lý.
11. **Làm sao tạo Index mới trên bảng `booking` đang có 10 triệu dòng ở Production mà KHÔNG làm đứng hệ thống đặt vé?**
    - **Đáp:** Dùng **`CREATE INDEX CONCURRENTLY`** (chỉ giữ `SHARE UPDATE EXCLUSIVE` lock — cho phép `SELECT`/`INSERT`/`UPDATE`/`DELETE` bình thường trong lúc build Index!). *(Lưu ý: `CREATE INDEX CONCURRENTLY` không chạy được bên trong transaction block — trong Flyway phải tắt transaction cho file migration đó bằng `V__...sql.conf` với `executeInTransaction=false`!)*
12. **Trong `cinema-booking`, nếu bạn được giao tối ưu DB khi hệ thống tăng gấp 100 lần traffic, bạn sẽ sửa ngay 3 chỗ nào?**
    - **Đáp (Cực ăn điểm phỏng vấn — chứng tỏ bạn làm chủ 100% dự án!):**
      1. Xóa 2 Index dư thừa `idx_sold_seat_showtime` và `idx_booking_seat_booking_id` để giảm gấp đôi ghi B-Tree khi chốt vé.
      2. Thêm Expression Index `CREATE INDEX ON movie_genre (LOWER(genre))` (khớp `cb.lower(genreJoin)`) và Composite Index `booking(status, created_at DESC)` cho Admin filter.
      3. Đổi `GET /api/bookings` của Admin từ `OFFSET` sang Keyset Pagination (hoặc `Slice`), và cache Redis / tách Read Model cho API `GET /api/bookings/stats` thay vì `SUM()` trực tiếp trên bảng `booking`!

---

## Checklist thực hành cuối ngày (khi nào bật Docker ở nhà — 15 phút)
```powershell
# 1. Bật mỗi container postgres (siêu nhẹ, tốn ~50MB RAM!)
docker compose up -d postgres

# 2. Chui vào booking_db & cinema_db chạy thử EXPLAIN (ANALYZE, BUFFERS) thật:
docker exec -it cinema-postgres-1 psql -U booking -d booking_db
```
Bên trong `psql`:
```sql
-- Xem toàn bộ index hiện có của booking_db:
\di+

-- Thử chạy EXPLAIN (ANALYZE, BUFFERS) cho 2 query thật:
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM booking WHERE user_id = 'user1' ORDER BY created_at DESC;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id FROM booking WHERE status = 'PENDING' AND expires_at < now() ORDER BY expires_at ASC LIMIT 100;

-- Xem thống kê index đang dùng hay dư thừa:
SELECT relname AS table_name, indexrelname AS index_name, idx_scan, pg_size_pretty(pg_relation_size(indexrelid)) AS size
  FROM pg_stat_user_indexes
 ORDER BY relname, indexrelname;
```
