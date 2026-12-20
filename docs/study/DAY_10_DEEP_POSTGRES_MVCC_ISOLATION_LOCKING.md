# DAY 10 — Deep Dive: PostgreSQL MVCC, Isolation Levels & Locking Toàn Tập

> **Mục tiêu (~2 giờ đọc sâu & thực hành tư duy):** Hiểu tận gốc cách PostgreSQL vận hành đa luồng bên dưới lớp vỏ SQL (MVCC, `xmin`/`xmax`, VACUUM, Isolation, Row Locks, `SKIP LOCKED`, Deadlock), so sánh trực diện với MySQL InnoDB, và đọc vị từng dòng code chống tranh chấp trong dự án `cinema-booking`.
>
> **File thực tế trong repo được mổ xẻ:** `Booking.java`, `SoldSeat.java`, `BookingExpiryService.java`, `BookingExpiryJob.java`, `BookingSagaService.java`, `BookingSagaTxService.java`, `Payment.java`, `OutboxRelay.java`, `ADR-0004`.

---

## Chương 1: PostgreSQL MVCC Internals — Dễ hiểu nhưng Sâu sắc

### 1.1. Ẩn dụ "Cuốn sổ cái không bao giờ dùng tẩy"
Hãy tưởng tượng một phòng vé có 10 nhân viên đọc lịch chiếu và 1 kế toán đang sửa giá vé.
- **Cách cổ điển (Lock-based):** Kế toán khóa luôn cuốn sổ lại, 10 nhân viên đứng chờ tới khi kế toán sửa xong. Đọc chặn ghi, ghi chặn đọc → hệ thống nghẽn cổ chai.
- **Cách của PostgreSQL — MVCC (Multi-Version Concurrency Control):** Không ai dùng tẩy xóa dữ liệu cũ. Khi sửa 1 dòng, PostgreSQL **gạch chéo dòng cũ** (đánh dấu hết hiệu lực) và **viết thêm 1 dòng mới** ở phía dưới. Mỗi nhân viên bước vào sẽ cầm một "tấm ảnh chụp thời điểm" (**Snapshot**) và chỉ nhìn thấy những dòng hợp lệ tại thời điểm tấm ảnh đó được chụp.

Hệ quả vàng của MVCC:
- **Reader KHÔNG chặn Writer** (`SELECT` không cản trở `UPDATE`/`DELETE`).
- **Writer KHÔNG chặn Reader** (`UPDATE`/`DELETE` không cản trở `SELECT` thông thường).
- **Writer CHỈ chặn Writer** khi cùng sửa trên đúng **một dòng (tuple)**!

### 1.2. Các cột ẩn trên mỗi dòng (Tuple Header): `xmin`, `xmax`, `ctid`
Mỗi dòng dữ liệu vật lý trong trang đĩa (heap page 8KB) của PostgreSQL gọi là một **Tuple**. Ngoài các cột bạn khai báo (`id`, `status`, `version`), mỗi tuple đều có các cột hệ thống ẩn (có thể `SELECT` trực tiếp để kiểm chứng!):

```sql
SELECT ctid, xmin, xmax, id, status, version FROM booking LIMIT 3;
```

| Cột ẩn | Ý nghĩa vật lý | Ví dụ |
| :--- | :--- | :--- |
| **`ctid`** | Tọa độ vật lý `(page_number, tuple_index)` trên đĩa | `(0, 1)` → trang 0, dòng số 1 |
| **`xmin`** | **Transaction ID (XID)** của giao dịch đã **INSERT** (tạo ra) phiên bản dòng này | `100` |
| **`xmax`** | **XID** của giao dịch đã **DELETE** hoặc **UPDATE** (khai tử) dòng này, hoặc đang giữ Row Lock (`0` nếu còn sống và không bị lock) | `0` (còn sống) hoặc `105` (đã bị sửa/xóa bởi Tx 105) |

> **Bí mật ít người để ý:** Trong PostgreSQL, **`UPDATE` thực chất là `DELETE` (đánh dấu `xmax` trên tuple cũ) + `INSERT` (tạo tuple mới với `xmin` mới)**!

Hãy nhìn vòng đời của một đơn `booking` trên đĩa khi chạy 3 giao dịch:
1. **Tx `100` (`INSERT`):** Tạo tuple `ctid=(0,1)` với `xmin=100, xmax=0, status='PENDING'`.
2. **Tx `105` (`UPDATE` sang `CONFIRMED`):**
   - Ghi `xmax=105` vào tuple cũ `(0,1)`.
   - Chèn tuple mới `(0,2)` với `xmin=105, xmax=0, status='CONFIRMED'`.
3. **Tx `105` chưa `COMMIT`, Tx `106` chạy `SELECT`:** Nhờ quy tắc Snapshot Visibility, Tx `106` thấy `(0,1)` và bỏ qua `(0,2)`.
4. **Tx `105` `ROLLBACK`:** PostgreSQL KHÔNG xóa lại `(0,2)` ngay. Nó chỉ đánh dấu trong `pg_xact` (CLOG) rằng XID `105` là `ABORTED`. Mọi giao dịch sau sẽ bỏ qua `xmax=105` trên `(0,1)` (coi như còn sống) và phớt lờ `(0,2)` (coi như rác).

### 1.3. Quy tắc Hiển thị Snapshot (Snapshot Visibility Rules)
Khi một giao dịch (hoặc một câu lệnh trong `READ COMMITTED`) lấy một **Snapshot**, snapshot đó chứa 3 thông tin: `xmin_snap` (XID nhỏ nhất còn đang chạy), `xmax_snap` (XID tiếp theo sẽ cấp), và danh sách các XID đang hoạt động (`in-progress`).

Một tuple được coi là **nhìn thấy (visible)** với Snapshot hiện tại nếu thỏa **CẢ HAI** điều kiện:
1. **Điều kiện sinh (`xmin`):** `xmin` đã `COMMIT` **và** không nằm trong danh sách đang chạy tại thời điểm chụp snapshot (và `< xmax_snap`). (Hoặc `xmin` chính là XID của giao dịch hiện tại).
2. **Điều kiện tử (`xmax`):** Một trong các trường hợp sau:
   - `xmax = 0` (chưa ai xóa/sửa), **HOẶC**
   - `xmax` đã `ABORTED` (người sửa bị rollback), **HOẶC**
   - `xmax` vẫn đang chạy (chưa commit) hoặc commit **sau** thời điểm chụp snapshot (và `xmax` không phải là chính mình).

*(Tối ưu hóa ngầm: Lần đầu tiên một giao dịch kiểm tra trạng thái commit của `xmin`/`xmax` trong `pg_xact`, nó sẽ ghi đè **Hint Bits** ngay vào header của tuple để các lần đọc sau không cần tra bảng trạng thái nữa.)*

### 1.4. Dead Tuples, Table Bloat & Bộ ba `VACUUM` / `VACUUM FULL` / `ANALYZE`
Vì `UPDATE` và `DELETE` không xóa ngay tuple cũ, khi không còn giao dịch nào trên toàn hệ thống có thể nhìn thấy tuple cũ nữa, nó trở thành **Dead Tuple (Tuple chết / rác)**.

Nếu bảng `outbox_event` hoặc `booking` bị `UPDATE` hàng triệu lần mỗi ngày mà không dọn dẹp:
- File bảng phình to bất thường (**Table Bloat**) dù số dòng thực rất ít (10.000 dòng sống nhưng nặng 5GB!).
- Các câu lệnh `Seq Scan` và cả `Index Scan` (trỏ tới dead tuples) chậm dần đều.

| Lệnh / Cơ chế | Làm gì? | Khóa bảng (Lock)? | Trả dung lượng đĩa về OS? | Khi nào dùng? |
| :--- | :--- | :--- | :--- | :--- |
| **`VACUUM`** | Đánh dấu vùng chứa Dead Tuples trong **FSM (Free Space Map)** là "trống" để `INSERT`/`UPDATE` mới ghi đè vào, đồng thời cập nhật **Visibility Map** (giúp Index-Only Scan). | **KHÔNG** chặn đọc/ghi thường (`SHARE UPDATE EXCLUSIVE`). | Thường **KHÔNG** (trừ các trang trống hoàn toàn ở cuối file). | Chạy định kỳ, an toàn trên Production. |
| **`autovacuum`** | Daemon nền tự chạy `VACUUM` + `ANALYZE` khi số dead tuples vượt ngưỡng: `autovacuum_vacuum_threshold` (50) + `scale_factor` (20%) × số dòng bảng. | Không chặn đọc/ghi. | Không. | **Bắt buộc luôn BẬT**. Với bảng lớn (10M dòng), 20% = 2M dead tuples là quá trễ → phải hạ `autovacuum_vacuum_scale_factor = 0.01` cho riêng bảng nóng! |
| **`VACUUM FULL`** | Chép toàn bộ dòng sống sang một file mới tinh, xây lại toàn bộ index, rồi xóa file cũ. | **CÓ — `ACCESS EXCLUSIVE`!** Khóa cứng **mọi** `SELECT`, `INSERT`, `UPDATE`, `DELETE` cho tới khi xong! | **CÓ** (thu nhỏ file thực sự). | **Tuyệt đối cẩn thận trên Production!** Trong thực tế Production dùng extension **`pg_repack`** để thu gọn bảng online không downtime. |
| **`ANALYZE`** | Lấy mẫu dữ liệu bảng để cập nhật thống kê phân bố (`pg_statistic`: độ chọn lọc, giá trị phổ biến, histogram) cho Query Planner chọn đúng Index. | Không chặn đọc/ghi. | Không. | Sau khi import/xóa dữ liệu lượng lớn hoặc để `autovacuum` tự chạy. |

### 1.5. Transaction ID Wraparound — "Quả bom hẹn giờ 2 tỷ giao dịch"
- XID trong PostgreSQL là số nguyên không dấu **32-bit** (~4.29 tỷ giá trị), vận hành theo **vòng tròn (modulo $2^{32}$)**: một nửa vòng (~2.14 tỷ) là **quá khứ**, nửa vòng kia là **tương lai**.
- Nếu một bảng có tuple cũ mang `xmin = 100` và hệ thống chạy vượt quá 2.14 tỷ giao dịch mà không dọn, XID `100` bỗng nhiên nhảy sang nửa "tương lai" → **toàn bộ dữ liệu cũ biến mất khỏi tầm nhìn!**
- **Cơ chế tự vệ của PostgreSQL:**
  1. `VACUUM` định kỳ thực hiện **Freeze** (`VACUUM FREEZE`): khi tuổi của `xmin` vượt `vacuum_freeze_min_age` (mặc định 50 triệu) hoặc tuổi bảng `age(relfrozenxid)` vượt `autovacuum_freeze_max_age` (mặc định 200 triệu), PostgreSQL đánh dấu cờ **Frozen** trên tuple (mọi giao dịch tương lai đều coi là "luôn luôn đã commit từ cổ đại").
  2. Nếu vì lý do nào đó (tắt `autovacuum`, hoặc có một transaction treo mở suốt nhiều ngày làm `VACUUM` không freeze được) mà hệ thống tiến sát giới hạn còn cách wraparound ~3 triệu XID, PostgreSQL sẽ **từ chối mọi lệnh ghi mới** với lỗi khẩn cấp: `ERROR: database is not accepting commands to avoid wraparound data loss`, buộc DBA chạy `VACUUM` ở single-user mode.

---

## Chương 2: 5 Hiện tượng Tranh chấp (Read/Write Phenomena) với Timeline từng Mili-giây

Để không bao giờ nhầm lẫn khi phỏng vấn, hãy xem timeline từng mili-giây của 5 hiện tượng kinh điển.

### 2.1. Dirty Read (Đọc dữ liệu bẩn / chưa commit)
*Định nghĩa:* Tx A đọc được thay đổi mà Tx B **chưa `COMMIT`** (và sau đó Tx B `ROLLBACK`).

| Thời điểm | Tx A (Kiểm tra vé) | Tx B (Sửa giá / trạng thái) | Dữ liệu thực tế |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `BEGIN;` | `BEGIN;` | `price = 100k` |
| `T = 10ms` | | `UPDATE seat SET price = 50k WHERE id = 1;` *(chưa commit)* | Tạm: `50k` |
| `T = 20ms` | `SELECT price FROM seat WHERE id = 1;` → đọc thấy **`50k`**! | | Tx A dùng `50k` xuất hóa đơn |
| `T = 30ms` | `COMMIT;` | `ROLLBACK;` *(lỗi mạng, hủy sửa)* | Thực tế vẫn là `100k`! |

> **Ghi nhớ:** PostgreSQL **KHÔNG BAO GIỜ** cho phép Dirty Read, ngay cả khi bạn set `SET TRANSACTION ISOLATION LEVEL READ UNCOMMITTED` (PostgreSQL âm thầm nâng lên `READ COMMITTED`).

### 2.2. Non-Repeatable Read (Đọc không lặp lại)
*Định nghĩa:* Trong cùng 1 giao dịch, Tx A đọc **cùng một dòng** 2 lần nhưng nhận được **2 giá trị khác nhau** vì Tx B đã `UPDATE` và `COMMIT` ở giữa.

| Thời điểm | Tx A (`READ COMMITTED`) | Tx B (`READ COMMITTED`) | Trạng thái `booking #1` |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `BEGIN;` | `BEGIN;` | `status = 'PENDING'` |
| `T = 10ms` | `SELECT status FROM booking WHERE id = 1;` → **`PENDING`** | | |
| `T = 20ms` | *(đang xử lý logic Java mất 30ms...)* | `UPDATE booking SET status = 'EXPIRED' WHERE id = 1;` | |
| `T = 30ms` | | `COMMIT;` | **`EXPIRED`** |
| `T = 50ms` | `SELECT status FROM booking WHERE id = 1;` → **`EXPIRED`**! | | Cùng 1 dòng, 2 lần đọc khác nhau |

### 2.3. Phantom Read (Đọc bóng ma)
*Định nghĩa:* Trong cùng 1 giao dịch, Tx A chạy lại **cùng một truy vấn điều kiện `WHERE`** 2 lần nhưng thấy **số lượng dòng thay đổi** (xuất hiện thêm hoặc biến mất dòng mới) do Tx B vừa `INSERT`/`DELETE` và `COMMIT`.

| Thời điểm | Tx A (`READ COMMITTED`) | Tx B (`READ COMMITTED`) | Số ghế đã bán của suất #99 |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `BEGIN;` | `BEGIN;` | 10 ghế |
| `T = 10ms` | `SELECT count(*) FROM sold_seat WHERE showtime_id = 99;` → **`10`** | | |
| `T = 20ms` | | `INSERT INTO sold_seat(showtime_id, seat_code) VALUES (99, 'B5');` | |
| `T = 25ms` | | `COMMIT;` | **11 ghế** |
| `T = 40ms` | `SELECT count(*) FROM sold_seat WHERE showtime_id = 99;` → **`11`**! | | Xuất hiện thêm 1 "bóng ma" `B5` |

### 2.4. Lost Update (Mất cập nhật — Sát thủ số 1 trong thực tế)
*Định nghĩa:* Cả Tx A và Tx B cùng đọc một giá trị, tự tính toán ở tầng ứng dụng (read-modify-write), rồi cùng ghi đè lên nhau — khiến kết quả của giao dịch ghi trước bị **bốc hơi không dấu vết**.

#### Kịch bản A: Ví điện tử kinh điển (số dư ban đầu = `1,000,000đ`)
| Thời điểm | Tx A (Nạp +200k) | Tx B (Mua vé -150k) | `balance` trong DB |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `SELECT balance` → `1,000k` | `SELECT balance` → `1,000k` | `1,000k` |
| `T = 10ms` | Java tính: `1,000k + 200k = 1,200k` | Java tính: `1,000k - 150k = 850k` | `1,000k` |
| `T = 20ms` | `UPDATE wallet SET balance = 1200k; COMMIT;` | | `1,200k` |
| `T = 30ms` | | `UPDATE wallet SET balance = 850k; COMMIT;` | **`850k`!** (Mất sạch 200k vừa nạp!) |

#### Kịch bản B: Thực chiến trong `cinema-booking` (`BookingExpiryService` vs `PaymentSucceeded` nếu KHÔNG có `@Version`)
Giả sử đơn `booking #B1` (`PENDING`, ghế `A5`) hết hạn lúc `12:00:00`, và webhook thanh toán thành công cũng về đúng `12:00:00`:

| Thời điểm | Tx A (`BookingExpiryService`) | Tx B (`BookingSagaTxService.confirmOrRequestRefund`) | `booking.status` & Hệ quả |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `SELECT * FROM booking WHERE id = B1` → `PENDING` | | `PENDING` |
| `T = 5ms` | | `SELECT * FROM booking WHERE id = B1` → `PENDING` | `PENDING` |
| `T = 10ms` | Kiểm tra `expiresAt < now` → Đúng! Gọi `booking.expire()` | Insert `sold_seat(showtime, 'A5', B1)` thành công! | `PENDING` |
| `T = 15ms` | `UPDATE booking SET status = 'EXPIRED' WHERE id = B1; COMMIT;` + **Nhả ghế A5 trên Redis!** | | **`EXPIRED`** (Ghế A5 hiện trống cho người khác mua!) |
| `T = 25ms` | | `UPDATE booking SET status = 'CONFIRMED' WHERE id = B1; COMMIT;` (ghi đè `EXPIRED`!) | **`CONFIRMED`** — **Thảm họa!** Đã phát event `BookingExpired`, đã nhả ghế Redis cho khách khác, nhưng DB lại đè thành `CONFIRMED`! |

→ **Cách chống Lost Update:** Atomic SQL (`SET balance = balance + 200k`), Pessimistic Lock (`SELECT ... FOR UPDATE`), Optimistic Lock (`@Version` — cách `cinema-booking` dùng!), hoặc mức `REPEATABLE READ` trở lên (tự báo lỗi conflict).

### 2.5. Write Skew (Lệch ghi — Cái bẫy chết người vượt qua cả `REPEATABLE READ`!)
*Định nghĩa:* Hai giao dịch cùng đọc một tập dữ liệu chồng chéo, kiểm tra một **bất biến nghiệp vụ (invariant)** trên tập đó, rồi mỗi giao dịch đi **cập nhật/chèn vào 2 DÒNG KHÁC NHAU**. Vì chúng không sửa chung 1 dòng, Snapshot Isolation (`REPEATABLE READ`) cho cả hai commit thành công — nhưng **bất biến nghiệp vụ bị phá vỡ!**

#### Kịch bản kinh điển: "2 bác sĩ cùng xin nghỉ trực" (Quy định: luôn phải có ít nhất 1 bác sĩ trực)
Ban đầu: Bác sĩ Alice (`on_call = true`), Bác sĩ Bob (`on_call = true`).

| Thời điểm | Tx A (Alice xin nghỉ — `REPEATABLE READ`) | Tx B (Bob xin nghỉ — `REPEATABLE READ`) | Số bác sĩ đang trực |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `BEGIN ISOLATION LEVEL REPEATABLE READ;` | `BEGIN ISOLATION LEVEL REPEATABLE READ;` | 2 (Alice, Bob) |
| `T = 10ms` | `SELECT count(*) FROM doctors WHERE on_call = true;` → **`2`** (≥ 2, yên tâm nghỉ!) | | 2 |
| `T = 15ms` | | `SELECT count(*) FROM doctors WHERE on_call = true;` → **`2`** (≥ 2, yên tâm nghỉ!) | 2 |
| `T = 25ms` | `UPDATE doctors SET on_call = false WHERE name = 'Alice';` *(khóa dòng Alice)* | | 1 |
| `T = 30ms` | | `UPDATE doctors SET on_call = false WHERE name = 'Bob';` *(khóa dòng Bob — KHÔNG đụng Alice!)* | 0 |
| `T = 35ms` | `COMMIT;` → **THÀNH CÔNG!** | `COMMIT;` → **THÀNH CÔNG!** | **0 bác sĩ trực!!** |

#### Ánh xạ sang `cinema-booking`: "2 người cùng đặt ghế cuối / đặt cùng 1 ghế không có UNIQUE constraint"
Giả sử bạn KHÔNG đặt `UNIQUE(showtime_id, seat_code)` trên bảng `sold_seat` và chỉ check bằng Java trong `@Transactional(isolation = REPEATABLE_READ)`:
1. Tx A và Tx B cùng `SELECT count(*) FROM sold_seat WHERE showtime_id = 1 AND seat_code = 'A5'` → Cả hai đều thấy `0`!
2. Tx A `INSERT INTO sold_seat(id=101, showtime_id=1, seat_code='A5', booking_id=B1)` → Tạo tuple mới `id=101`.
3. Tx B `INSERT INTO sold_seat(id=102, showtime_id=1, seat_code='A5', booking_id=B2)` → Tạo tuple mới `id=102` (**khác dòng với Tx A!**).
4. **Cả hai cùng `COMMIT` thành công ở mức `REPEATABLE READ`!** Ghế `A5` bị bán 2 lần!

> **Tại sao `REPEATABLE READ` trên PostgreSQL không chặn được Write Skew?**
> Vì `REPEATABLE READ` của PostgreSQL là **Snapshot Isolation**: nó chỉ phát hiện xung đột **Write–Write trên cùng một tuple**. Trong Write Skew, xung đột là **Read–Write (rw-dependency)**: thứ Tx A đọc bị Tx B sửa (hoặc chèn mới), và thứ Tx B đọc bị Tx A sửa — nhưng tập ghi của 2 bên rời nhau!
>
> **3 cách chặn Write Skew triệt để:**
> 1. **`SERIALIZABLE` Isolation** (PostgreSQL dùng thuật toán **SSI — Serializable Snapshot Isolation**, theo dõi các predicate lock `SIREAD` để phát hiện vòng tròn phụ thuộc Read–Write và hủy 1 bên với SQLSTATE `40001`).
> 2. **DB Constraint** (`UNIQUE(showtime_id, seat_code)` như `SoldSeat.java`, hoặc `EXCLUDE USING gist` cho chống trùng khung giờ chiếu).
> 3. **Materialize Conflict (Pessimistic Lock trên một dòng cha chung):** Ví dụ `SELECT id FROM showtime WHERE id = 1 FOR UPDATE` để ép mọi giao dịch liên quan suất chiếu đó xếp hàng tuần tự (nhưng giảm throughput rất mạnh).

---

## Chương 3: 4 Mức Isolation & So sánh trực diện PostgreSQL vs MySQL (InnoDB)

### 3.1. Bảng 4 mức Isolation: Chuẩn ANSI SQL vs PostgreSQL vs MySQL (InnoDB)

| Mức Isolation | Dirty Read | Non-Repeatable Read | Phantom Read | Lost Update | Write Skew |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **`READ UNCOMMITTED`** | Chuẩn: Có<br>**PG: Không** (= RC)<br>MySQL: Có | Có | Có | Có | Có |
| **`READ COMMITTED`** *(Mặc định PG)* | Không | **Có** | **Có** | **Có** | **Có** |
| **`REPEATABLE READ`** *(Mặc định MySQL)* | Không | Không | Chuẩn: Có<br>**PG: Không!**<br>**MySQL: Không*** | **PG: Không** (báo lỗi `40001`)<br>**MySQL: Vẫn có** nếu đọc thường rồi `UPDATE`! | **Có** (cả PG & MySQL nếu không lock) |
| **`SERIALIZABLE`** | Không | Không | Không | Không | **Không** |

*\*Lưu ý tinh tế về MySQL InnoDB ở `REPEATABLE READ`:* Với `SELECT` thường (consistent read), InnoDB dùng MVCC snapshot nên không thấy Phantom; với locking read (`SELECT ... FOR UPDATE` / `UPDATE ... WHERE`), InnoDB dùng **Next-Key Locks (Record Lock + Gap Lock)** khóa luôn khoảng trống index để chặn `INSERT` xen vào. Tuy nhiên, nếu bạn chạy 1 câu `SELECT` thường rồi chạy 1 câu `UPDATE` đụng dòng mới do Tx khác commit, InnoDB vẫn có hiện tượng "Phantom xuất hiện trong current read".

### 3.2. Cuộc đối đầu Phỏng vấn Kinh điển: PostgreSQL vs MySQL (InnoDB)

Đây là một trong những câu hỏi phân loại Junior và Mid/Senior rõ nhất:

| Tiêu chí | PostgreSQL | MySQL (InnoDB) |
| :--- | :--- | :--- |
| **Mức Isolation mặc định** | **`READ COMMITTED`** | **`REPEATABLE READ`** |
| **Cách lưu phiên bản cũ (MVCC)** | Lưu **ngay trong Heap Table** cùng dữ liệu sống (`xmin`/`xmax`) → Cần `VACUUM` dọn Dead Tuples; `ROLLBACK` siêu nhanh ($O(1)$). | Ghi đè trực tiếp trên Clustered Index, đẩy bản cũ vào **Undo Log** → Không gây Table Bloat nặng như PG, nhưng `ROLLBACK` giao dịch lớn tốn công áp ngược Undo Log. |
| **Cơ chế khóa khoảng (Gap Lock)** | **KHÔNG CÓ Gap Lock.** | **CÓ Gap Lock & Next-Key Lock** ở `REPEATABLE READ` → Rất hay gây **Deadlock bất ngờ** khi `INSERT` song song vào cùng khoảng index! |
| **Khi 2 Tx cùng `UPDATE` 1 dòng ở `REPEATABLE READ`** | **First-Committer-Wins:** Tx thứ 2 chờ Tx 1 commit, sau đó **NÉM LỖI NGAY**: `ERROR: could not serialize access due to concurrent update` (SQLSTATE `40001`). **Ứng dụng BẮT BUỘC phải có cơ chế retry!** | Tx thứ 2 chờ Tx 1 commit, sau đó **đọc lại giá trị mới nhất (Current Read)** và ghi đè lên luôn — **KHÔNG ném lỗi** (dễ dính Lost Update nếu ứng dụng tính toán giá trị mới từ kết quả `SELECT` trước đó!). |
| **Khi 2 Tx cùng `UPDATE` 1 dòng ở `READ COMMITTED`** | Tx 2 chờ Tx 1 commit, rồi chạy cơ chế **EvalPlanQual (EPQ)**: đánh giá lại điều kiện `WHERE` trên phiên bản tuple mới nhất. Nếu vẫn khớp `WHERE` thì update tiếp, không khớp thì bỏ qua. | Tương tự: chờ lock xong rồi đọc lại dòng mới nhất để update. |
| **Cơ chế `SERIALIZABLE`** | **SSI (Serializable Snapshot Isolation)** — lạc quan, **Reader vẫn không chặn Writer**, chỉ abort (lỗi `40001`) khi phát hiện chu trình xung đột Read–Write. | **Strict 2PL (Two-Phase Locking)** — tự động biến mọi `SELECT` thường thành `SELECT ... LOCK IN SHARE MODE`, dẫn đến **Reader chặn Writer** rất nặng! |

### 3.3. Bẫy thực tế khi bật `REPEATABLE READ` / `SERIALIZABLE` trong Spring Boot
Nếu bạn viết:
```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public void transferMoney(...) { ... }
```
Trên PostgreSQL, chỉ cần 2 request chạm cùng 1 dòng là Postgres bắn ra `PSQLException` với SQLSTATE `40001` (Spring bọc thành `CannotAcquireLockException` / `CannotSerializeTransactionException`). **Spring KHÔNG tự retry!** Bạn bắt buộc phải bọc thêm `@Retryable(retryFor = ConcurrencyFailureException.class, maxAttempts = 3, backoff = @Backoff(delay = 50, multiplier = 2, random = true))` ở lớp ngoài `@Transactional`.

Đó là lý do hầu hết hệ thống Spring Boot + PostgreSQL (bao gồm `cinema-booking`) **giữ nguyên mặc định `READ COMMITTED`** và xử lý tranh chấp tường minh bằng `@Version`, `FOR UPDATE SKIP LOCKED`, hoặc `UNIQUE` constraint!

---

## Chương 4: Locking Toàn Tập trong PostgreSQL & Spring Data JPA

### 4.1. Optimistic Locking (`@Version`) — Mổ xẻ code thật trong `cinema-booking`

#### Tư tưởng cốt lõi
"Lạc quan rằng ít khi có 2 luồng sửa cùng 1 bản ghi tại cùng 1 mili-giây, nên lúc đọc **không khóa dòng DB**; chỉ đến lúc `UPDATE` mới kiểm tra xem phiên bản (`version`) có còn y như lúc mình đọc không."

#### Code thực tế trong repo
1. Trong `Booking.java` (dòng 85–87):
```java
@Version
@Column(name = "version", nullable = false)
private long version;
```
2. Trong `Payment.java` (dòng 62–64):
```java
@Version
@Column(nullable = false)
private Long version;
```
*(Chú ý nhỏ: `Booking` dùng primitive `long` khởi tạo `0`, còn `Payment` dùng wrapper `Long` — Hibernate tự khởi tạo `0L` khi `persist`, nhưng khi viết unit test thuần không qua Hibernate cần nhớ `version` của `Payment` ban đầu là `null`.)*

3. Câu SQL thực sự Hibernate sinh ra khi `BookingExpiryService.java` (dòng 63) gọi `bookingRepository.saveAndFlush(booking)`:
```sql
UPDATE booking
   SET status = 'EXPIRED',
       updated_at = $1,
       version = 1              -- tăng version lên version_cũ + 1
 WHERE id = $2
   AND version = 0;             -- điều kiện chốt chặn lạc quan!
```

#### Điều gì xảy ra khi 2 luồng đua nhau?
Quay lại cuộc đua giữa `BookingExpiryService` (Tx A) và `BookingSagaTxService.confirmOrRequestRefund` (Tx B) trên cùng `booking #B1` (đang có `version = 0`):
- **T = 0ms:** Cả Tx A và Tx B đều đọc `booking #B1` với `status = PENDING, version = 0`.
- **T = 10ms:** Tx B (`PaymentSucceeded`) insert `sold_seat` xong và chạy `UPDATE booking SET status = 'CONFIRMED', version = 1 WHERE id = B1 AND version = 0` → PostgreSQL khóa dòng `B1`, cập nhật thành công (`affected rows = 1`), `COMMIT`!
- **T = 15ms:** Tx A (`BookingExpiryService`) chạy `UPDATE booking SET status = 'EXPIRED', version = 1 WHERE id = B1 AND version = 0`.
  - Ở mức `READ COMMITTED`, PostgreSQL chờ Tx B commit, sau đó kiểm tra lại `WHERE id = B1 AND version = 0` trên phiên bản mới (`version = 1`) → **KHÔNG KHỚP** → trả về **`affected rows = 0`**!
- Hibernate thấy `affected rows == 0` → lập tức ném `StaleObjectStateException`, Spring Data JPA dịch thành **`ObjectOptimisticLockingFailureException`** (lớp con của `OptimisticLockingFailureException`) → rollback toàn bộ Tx A (kể cả lệnh `outboxWriter.write(BOOKING_EXPIRED)` và **KHÔNG** chạy callback `afterCommit` nhả ghế Redis!).

#### Xử lý `OptimisticLockingFailureException`: Retry hay Bỏ qua?
Đây là chỗ thể hiện tư duy thiết kế sắc bén trong `cinema-booking`:

| Tình huống | Chiến lược xử lý | Code thực tế trong `cinema-booking` |
| :--- | :--- | :--- |
| **`BookingExpiryJob` thua cuộc đua** | **BỎ QUA (Skip, KHÔNG retry!)** — Vì đơn đã bị luồng khác (thanh toán hoặc người dùng hủy) thay đổi trạng thái rồi, việc hết hạn không còn ý nghĩa. | `BookingExpiryJob.java` (dòng 57–58):<br>`catch (OptimisticLockingFailureException ex) { log.debug("Booking {} modified concurrently during expiry; skipping", bookingId); }` |
| **`BookingSagaTxService` (`PaymentSucceeded`) thua cuộc đua** | **RETRY!** — Nếu `BookingExpiryService` thắng trước và chuyển đơn sang `EXPIRED`, Kafka consumer của `BookingSagaTxService` bị ném `OptimisticLockingFailureException` → rollback toàn bộ Tx (bao gồm cả `sold_seat` và `inboxGuard.markProcessed`!) → Kafka redeliver event → lần chạy lại đọc thấy `booking.status == EXPIRED` (dòng 88 `BookingSagaTxService.java`) → phát event **`RefundRequested`** hoàn tiền cho khách! | `BookingSagaTxService.java` (dòng 88–100): Nhánh `if (booking.getStatus() == BookingStatus.EXPIRED \|\| ...)` tự động kích hoạt hoàn tiền khi retry. |
| **2 Request người dùng bấm sửa cùng 1 cấu hình/hồ sơ** | **Trả `HTTP 409 Conflict`** (hoặc `412 Precondition Failed` với `ETag`) để người dùng tải lại dữ liệu mới rồi quyết định. | Không tự mù quáng retry ghi đè thay đổi của người kia. |

> **Chi tiết hay trong `BookingExpiryService.java` (dòng 75–89):** Tại sao lệnh nhả ghế Redis `seatHoldStore.releaseSeats(...)` được bọc trong `TransactionSynchronization.afterCommit()`? Vì nếu chạy trước khi `COMMIT`, lỡ `saveAndFlush` dính `OptimisticLockingFailureException` (hoặc DB crash khi commit), ghế Redis đã bị nhả mất trong khi DB vẫn chưa `EXPIRED`!

---

### 4.2. Pessimistic Locking (`SELECT ... FOR UPDATE`) & 4 Row Lock Modes

Khi tỷ lệ xung đột **cao** (ví dụ hàng trăm request trừ tồn kho 1 sản phẩm flash-sale, hoặc trừ số dư ví cùng 1 tài khoản), Optimistic Lock sẽ gây bão retry lãng phí CPU → dùng **Pessimistic Locking**: khóa ngay lúc đọc, giữ khóa cho đến khi `COMMIT` hoặc `ROLLBACK`.

Trong Spring Data JPA:
```java
@Lock(LockModeType.PESSIMISTIC_WRITE) // Sinh ra: SELECT ... FOR UPDATE
@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "2000"))
@Query("SELECT b FROM Booking b WHERE b.id = :id")
Optional<Booking> findByIdForUpdate(@Param("id") UUID id);
```

#### 4 Chế độ khóa dòng (Row-Level Lock Modes) trong PostgreSQL
Khác với suy nghĩ phổ thông là chỉ có `FOR UPDATE` và `FOR SHARE`, PostgreSQL có tới **4 mức khóa dòng** để tối ưu khóa ngoại (Foreign Key):

| Row Lock Mode | Tự động lấy bởi lệnh nào? | Mục đích & Phạm vi khóa | Xung đột với |
| :--- | :--- | :--- | :--- |
| **`FOR UPDATE`** | `SELECT ... FOR UPDATE`, `DELETE`, hoặc `UPDATE` **có sửa cột thuộc UNIQUE/PK index**. | Khóa mạnh nhất trên dòng: cấm mọi Tx khác sửa, xóa, hoặc khóa dòng này dưới mọi hình thức. | Mọi mode khác (`FOR UPDATE`, `FOR NO KEY UPDATE`, `FOR SHARE`, `FOR KEY SHARE`) |
| **`FOR NO KEY UPDATE`** | `UPDATE` **chỉ sửa các cột thường** (không đụng PK / cột có UNIQUE index làm đích FK). | Cho phép các bảng con vẫn `INSERT` tham chiếu khóa ngoại (`FOR KEY SHARE`) tới dòng này mà **không bị block**! | `FOR UPDATE`, `FOR NO KEY UPDATE`, `FOR SHARE` *(**KHÔNG** xung đột `FOR KEY SHARE`!)* |
| **`FOR SHARE`** | `SELECT ... FOR SHARE` | Khóa đọc chia sẻ: nhiều reader cùng giữ được, nhưng cấm mọi writer sửa/xóa dòng. | `FOR UPDATE`, `FOR NO KEY UPDATE` |
| **`FOR KEY SHARE`** | Tự động lấy bởi PostgreSQL khi bảng con `INSERT`/`UPDATE` cột **Foreign Key** trỏ tới dòng cha. | Chỉ đảm bảo dòng cha không bị `DELETE` hoặc đổi PK; vẫn cho phép `UPDATE` cột thường trên dòng cha! | **Chỉ** xung đột với `FOR UPDATE` (và `DELETE`)! |

> **Mẹo phỏng vấn ăn điểm tuyệt đối:** Nếu bạn dùng `SELECT ... FOR UPDATE` trên dòng cha (`booking`), mọi giao dịch khác `INSERT` vào bảng con (`booking_seat` có FK `booking_id`) sẽ bị **CHẶN** vì `FOR KEY SHARE` xung đột `FOR UPDATE`! Nếu bạn chỉ định sửa cột `status` (không đổi `id` và không xóa dòng), dùng `SELECT ... FOR NO KEY UPDATE` sẽ giúp tăng concurrency vượt trội!

#### Chống treo Connection Pool: `NOWAIT` vs `lock_timeout`
Không bao giờ để `SELECT ... FOR UPDATE` chờ vô thời hạn (sẽ làm cạn sạch HikariCP pool 10-20 connections trong vài giây!):
- **`SELECT ... FOR UPDATE NOWAIT`:** Nếu dòng đang bị Tx khác khóa, **fail ngay lập tức** (0ms) với lỗi `ERROR: could not obtain lock on row` (SQLSTATE `55P03`) → phù hợp khi muốn fail-fast.
- **`SET LOCAL lock_timeout = '2s';`** (hoặc `spring.jpa.properties` / native query): Chờ tối đa 2 giây, quá hạn thì hủy câu lệnh (SQLSTATE `55P03`). Dùng `SET LOCAL` để chỉ áp dụng trong transaction hiện tại, không làm bẩn connection trả về HikariCP!

---

### 4.3. `SELECT ... FOR UPDATE SKIP LOCKED` — Mổ xẻ `OutboxRelay.java`

#### Bài toán hàng đợi (Job Queue / Outbox Polling) trên nhiều Pod Kubernetes
Trong `cinema-booking`, mỗi service chạy nhiều replica (ví dụ 3 Pod `booking-service`), và **mỗi Pod** đều chạy `@Scheduled` quét bảng `outbox_event` mỗi `500ms` để đẩy event lên Kafka.

Hãy mổ xẻ từng dòng trong `common-lib/.../outbox/OutboxRelay.java`:
```java
private static final String SELECT_BATCH = """
        SELECT id, aggregate_id, topic, payload
          FROM outbox_event
         WHERE published_at IS NULL
         ORDER BY created_at
         LIMIT ?
         FOR UPDATE SKIP LOCKED
        """;
```
Luồng thực thi trong `relay()` & `publishBatch()` (dòng 50–83):
1. `transactionTemplate.execute(...)` mở một DB transaction.
2. `SELECT_BATCH` lấy tối đa `batchSize` (ví dụ `100`) dòng chưa gửi, **khóa chúng lại** và **bỏ qua mọi dòng đang bị Pod khác khóa**.
3. Với từng dòng trong lô:
   - `kafkaTemplate.send(topic, aggregateId, payload).get(sendTimeoutMs, MILLISECONDS)` — chờ Kafka broker xác nhận đã ghi.
   - `UPDATE outbox_event SET published_at = now() WHERE id = ?` — đánh dấu đã gửi.
4. Kết thúc `transactionTemplate` → PostgreSQL **`COMMIT`** và **nhả khóa** toàn bộ 100 dòng (lúc này `published_at` đã khác `NULL`, nên không Pod nào quét lại nữa).

> **Trade-off cần biết khi phỏng vấn:**
> - Nếu `kafkaTemplate.send().get()` ở dòng số 50 thành công, nhưng dòng số 51 timeout hoặc DB crash trước khi `COMMIT` → toàn bộ transaction rollback → 50 dòng đầu vẫn có `published_at IS NULL` và sẽ bị gửi lại lần sau! Đó chính là lý do comment của `OutboxRelay` ghi rõ: **"Delivery is at-least-once, so consumers are idempotent"** (bảo vệ bởi `InboxGuard` ở phía consumer!).
> - Nếu một batch lớn và Kafka chậm, giữ DB connection trong lúc chờ network I/O (`kafkaTemplate.send().get()`) sẽ chiếm connection trong HikariCP — do đó phải chỉnh `batchSize` vừa phải (ví dụ 50–100) và `sendTimeoutMs` ngắn (ví dụ 3–5s).

#### Sơ đồ 3 Pod Kubernetes quét song song 300 dòng `outbox_event` (batch = 100)

```text
Bảng outbox_event có 300 dòng đang chờ: [Row 1..100] [Row 101..200] [Row 201..300]

(1) KHÔNG LOCK (SELECT ... LIMIT 100):
    Pod-1 ──▶ lấy Row 1..100 ──▶ gửi Kafka (x1)
    Pod-2 ──▶ lấy Row 1..100 ──▶ gửi Kafka (TRÙNG x2!)
    Pod-3 ──▶ lấy Row 1..100 ──▶ gửi Kafka (TRÙNG x3!)
    ❌ Tốn gấp 3 băng thông Kafka, bão duplicate message!

(2) CHỈ DÙNG FOR UPDATE (SELECT ... LIMIT 100 FOR UPDATE):
    Pod-1 ──▶ khóa Row 1..100 ──▶ gửi Kafka (mất 200ms) ──▶ COMMIT
    Pod-2 ──▶ ĐỨNG CHỜ Pod-1 suốt 200ms... rồi mới được đi tiếp!
    Pod-3 ──▶ ĐỨNG CHỜ Pod-1 suốt 200ms... rồi mới được đi tiếp!
    ❌ Mất hoàn toàn khả năng scale ngang (chạy 3 Pod tốc độ bằng 1 Pod)!

(3) FOR UPDATE SKIP LOCKED (OutboxRelay.java hiện tại):
    Pod-1 ──▶ khóa [Row 1..100]   ──▶ gửi Kafka ──▶ UPDATE published_at ──▶ COMMIT
    Pod-2 ──▶ bỏ qua 1..100, khóa [Row 101..200] ──▶ gửi Kafka ──▶ COMMIT
    Pod-3 ──▶ bỏ qua 1..200, khóa [Row 201..300] ──▶ gửi Kafka ──▶ COMMIT
    ✅ Cả 300 dòng xử lý XONG TRONG 1 NHỊP (~200ms), KHÔNG gửi trùng song song, scale tuyến tính!
```

*(Lưu ý về thứ tự — Ordering: `SKIP LOCKED` có thể làm 2 event cùng `aggregate_id` rơi vào 2 Pod khác nhau và gửi lên Kafka hơi lệch thứ tự nếu chúng nằm trong cùng 1 đợt poll. Nếu nghiệp vụ yêu cầu strict ordering theo `aggregate_id`, cần dùng Debezium CDC đọc WAL hoặc partition worker theo hash `aggregate_id`.)*

---

### 4.4. Database Deadlock — Cơ chế phát hiện & 4 Quy tắc Phòng chống Triệt để

#### Timeline Deadlock kinh điển trên 2 ghế `(A1, A2)` vs `(A2, A1)`
Giả sử không dùng Redis Lua mà khóa trực tiếp trên bảng `seat` trong PostgreSQL. Khách 1 chọn `["A1", "A2"]`, Khách 2 chọn `["A2", "A1"]`:

| Thời điểm | Tx A (Khách 1: `A1` → `A2`) | Tx B (Khách 2: `A2` → `A1`) | Đồ thị chờ (Wait-For Graph) |
| :--- | :--- | :--- | :--- |
| `T = 0ms` | `BEGIN;` | `BEGIN;` | Rỗng |
| `T = 5ms` | `SELECT * FROM seat WHERE code='A1' FOR UPDATE;` → **Giữ khóa `A1`** | `SELECT * FROM seat WHERE code='A2' FOR UPDATE;` → **Giữ khóa `A2`** | Tx A giữ `A1`, Tx B giữ `A2` |
| `T = 15ms` | `SELECT * FROM seat WHERE code='A2' FOR UPDATE;` → **Bị chặn (chờ Tx B)** | | `Tx A ──chờ──▶ Tx B` |
| `T = 20ms` | *(đang ngủ chờ...)* | `SELECT * FROM seat WHERE code='A1' FOR UPDATE;` → **Bị chặn (chờ Tx A)** | **`Tx A ──▶ Tx B ──▶ Tx A` (CHU TRÌNH!)** |
| `T = 1020ms` | *(Sau đúng `deadlock_timeout = 1s`)* PostgreSQL kích hoạt Deadlock Detector trên tiến trình chờ, phát hiện chu trình! | PostgreSQL chọn **Tx B làm nạn nhân (Victim)** và hủy giao dịch: `ERROR: deadlock detected` (SQLSTATE `40P01`), **nhả khóa `A2`**! | Chu trình bị phá vỡ |
| `T = 1021ms` | Tx A lập tức lấy được khóa `A2`, hoàn tất và `COMMIT`! | Ứng dụng nhận `DeadlockLoserDataAccessException` | Tx A thắng, Tx B cần retry |

> **Hiểu sâu về `deadlock_timeout` (mặc định `1s`):** PostgreSQL **KHÔNG** quét đồ thị Deadlock ngay tại thời điểm bị chặn (vì kiểm tra đồ thị rất tốn CPU lock manager, trong khi 99% lock chỉ chờ vài mili-giây là xong). Nó chỉ chạy thuật toán kiểm tra Deadlock sau khi một giao dịch đã chờ lock quá `deadlock_timeout`! Vì vậy, deadlocks xảy ra liên tục sẽ làm mỗi request nạn nhân bị đứng im ít nhất **1 giây**, kéo sập throughput toàn hệ thống.

#### 4 Quy tắc Vàng Phòng chống Deadlock Triệt để
1. **Canonical Lock Ordering (Thứ tự khóa nhất quán — Quan trọng nhất!):** Mọi giao dịch cần khóa nhiều dòng **bắt buộc phải sắp xếp khóa theo cùng một thứ tự tăng dần** (ví dụ `ORDER BY seat_code ASC` hoặc sort `List<String>` bằng Java trước khi loop `INSERT`/`UPDATE`). Cả Khách 1 và Khách 2 đều sẽ xin khóa `A1` trước rồi mới tới `A2` → chu trình chờ **bất khả thi về mặt toán học**! *(Hãy nhìn `Booking.java` dòng 90: `@OrderBy("seatCode ASC")` — nhờ đó khi `BookingSagaTxService` gọi `booking.seatCodes()` để `saveAll(soldSeats)`, các ghế luôn được insert theo thứ tự `A1` → `A2`!)*
2. **Giữ Transaction ngắn nhất có thể:** Tuyệt đối không gọi external REST API (như gọi cổng thanh toán VNPay/Stripe) hay thực hiện tác vụ nặng trong khi đang giữ row lock PostgreSQL.
3. **Dùng Lock nhẹ hơn hoặc chuyển sang Optimistic / Atomic Store:** Giữ chỗ tạm 10 phút đẩy sang Redis Lua (ADR-0004); tranh chấp trạng thái ít xung đột dùng `@Version`; update cột thường dùng `FOR NO KEY UPDATE` thay vì `FOR UPDATE`.
4. **Phòng thủ khi Deadlock vẫn lọt qua:** Thiết lập `lock_timeout` hợp lý + bắt `DeadlockLoserDataAccessException` (SQLSTATE `40P01`) để **retry có exponential backoff + random jitter** (tránh 2 giao dịch retry cùng mili-giây rồi lại khóa chéo nhau lần nữa).

---

## Chương 5: Toàn cảnh Phòng thủ 3 Lớp Chống Bán Trùng Ghế trong `cinema-booking`

Một câu hỏi cực hay khi trình bày dự án `cinema-booking` trước hội đồng phỏng vấn: *"Làm sao bạn chứng minh 1.000 người bấm đặt cùng 1 ghế A5 lúc mở bán bom tấn mà tuyệt đối không bao giờ xuất hiện 2 vé hợp lệ cho ghế A5 — kể cả khi Redis bị sập hoặc thanh toán về muộn đúng lúc hết giờ?"*

```mermaid
flowchart TD
    Req["1,000 Requests đồng thời đặt ghế A5, A6"] --> L1["LỚP 1: Redis Lua Atomic Script (SeatHoldStore)<br/>Check seat:sold + seat:hold:* -> SET EX 600 (Single-threaded, <1ms)"]
    L1 -->|999 Requests bị từ chối tức thì| Reject["HTTP 409 Conflict (Không đụng DB!)"]
    L1 -->|1 Request thắng| Pending["Tạo Booking PENDING (version=0) + Payment PENDING"]

    Pending --> Race{"Cuộc đua lúc gần hết 10 phút"}
    Race -->|Luồng 1: BookingExpiryJob| Exp["LỚP 2: JPA @Version trên Booking<br/>UPDATE booking SET status='EXPIRED', version=1 WHERE id=? AND version=0"]
    Race -->|Luồng 2: Kafka PaymentSucceeded| Confirm["BookingSagaTxService.confirmOrRequestRefund"]

    Confirm --> L3["LỚP 3: PostgreSQL sold_seat<br/>UNIQUE (showtime_id, seat_code)"]
    L3 -->|Thành công| UpdateB["UPDATE booking SET status='CONFIRMED', version=1 WHERE id=? AND version=0"]
    UpdateB -->|Thắng @Version| Done["Outbox: BookingConfirmed + Redis confirmSeats"]
    UpdateB -->|Thua @Version vì đã EXPIRED| RetryKafka["Rollback toàn bộ -> Kafka Retry -> Đọc thấy EXPIRED -> Outbox: RefundRequested"]

    L3 -->|Vi phạm UNIQUE uq_sold_seat_showtime_code| Comp["BookingSagaService bắt DataIntegrityViolationException<br/>Rollback Tx 1 -> Chạy Tx 2: compensateSoldSeatConflict<br/>Booking CANCELLED + Outbox: RefundRequested"]
```

### Phân tích từng lớp & Kịch bản "Thảm họa Kép"

| Lớp phòng thủ | Công nghệ / File thực tế | Chặn bài toán gì? | Điểm yếu nếu đứng một mình |
| :--- | :--- | :--- | :--- |
| **Lớp 1 (Tốc độ & Chặn tải)** | **Redis Lua Script** (`ADR-0004`, `SeatHoldStore`) với `noeviction` + AOF | Chặn 99.9% cuộc đua multi-seat `["A5", "A6"]` all-or-nothing trong `<1ms`, **không phải giữ DB row lock suốt 10 phút**. | Redis là in-memory: nếu Redis restart/failover mất key hold trong vài giây, 2 user vẫn có thể cùng tạo 2 `Booking PENDING` cho ghế `A5`. |
| **Lớp 2 (Chống đua chuyển trạng thái 1 đơn)** | **JPA `@Version`** (`Booking.java`, `Payment.java`, `BookingExpiryService.java`) | Chặn tuyệt đối cuộc đua **Lost Update** trên cùng 1 `Booking` giữa `BookingExpiryJob` (hết giờ) và `PaymentSucceeded` (thanh toán vừa tới). | `@Version` chỉ bảo vệ trên **cùng 1 dòng `booking`**. Nếu có **2 dòng `booking` khác nhau (`B1` và `B2`)** cùng chứa ghế `A5` (do Redis failover), `@Version` không biết nhau! |
| **Lớp 3 (Chốt chặn ACID & Tự phục hồi Saga)** | **PostgreSQL `UNIQUE(showtime_id, seat_code)`** (`SoldSeat.java`) + **Saga Compensation** (`BookingSagaService.java`, `BookingSagaTxService.java`) | Bảo chứng toán học ở tầng lưu trữ bền vững: **không thể tồn tại 2 bản ghi cùng `(showtime_id, seat_code)`** (chặn Write Skew ở mức DB). | Nếu chỉ có Lớp 3 mà bỏ Lớp 1, 1.000 người sẽ cùng qua bước chọn ghế, cùng đi thanh toán rồi 999 người phải chờ hoàn tiền → trải nghiệm tệ hại! |

#### Trace kịch bản "Thảm họa Kép" (Chứng minh độ bền vững)
Giả sử lúc `19:00:00`, Khách 1 tạo đơn `B1` giữ ghế `A5`. Lúc `19:02:00`, cụm Redis gặp sự cố và mất key `seat:hold:99:A5`. Lúc `19:02:05`, Khách 2 chọn ghế `A5` và tạo thành công đơn `B2` (`PENDING`). Cả Khách 1 và Khách 2 đều thanh toán thành công cách nhau 5ms!
1. `PaymentSucceeded(B1)` chạy `BookingSagaTxService.confirmOrRequestRefund`:
   - `inboxGuard.markProcessed(event1)` → ghi vào bảng `processed_event`.
   - `soldSeatRepository.saveAll([SoldSeat(99, 'A5', B1)])` + `flush()` → **Thành công!**
   - `bookingRepository.saveAndFlush(B1)` (`CONFIRMED`, `version: 0 → 1`) + ghi `Outbox(BookingConfirmed)`.
   - `COMMIT`! Khách 1 nhận vé hợp lệ.
2. 5ms sau, `PaymentSucceeded(B2)` chạy `confirmOrRequestRefund`:
   - `inboxGuard.markProcessed(event2)` → tạm ghi trong Tx 1.
   - `soldSeatRepository.saveAll([SoldSeat(99, 'A5', B2)])` + `flush()` → PostgreSQL chặn đứng bằng index **`uq_sold_seat_showtime_code`** → ném `DataIntegrityViolationException`!
   - **Điểm tinh tế ở `BookingSagaService.java` (dòng 27–35):** Do `try/catch` nằm **NGOÀI** boundary `@Transactional` của `BookingSagaTxService`, toàn bộ Tx 1 của `B2` **rollback sạch sẽ** (kể cả dòng `inboxGuard` của `event2`!).
   - Khối `catch` gọi `txService.compensateSoldSeatConflict(event2, payload)` trong một **Tx 2 mới tinh**:
     - Đánh dấu `inboxGuard.markProcessed(event2)` lần này thành công.
     - Chuyển `B2` sang `CANCELLED`.
     - Ghi `Outbox(BookingCancelled)` và **`Outbox(RefundRequested)`** → `payment-service` nhận event và tự động hoàn tiền 100% cho Khách 2.
     - Đặc biệt (dòng 199–209 `BookingSagaTxService.java`): Trước khi phát WebSocket `AVAILABLE` cho các ghế của `B2` (ví dụ `B2` đặt `["A5", "A6"]`), code truy vấn lại `soldSeatRepository.findSeatCodesByShowtimeId` để **lọc bỏ `A5`**, chỉ báo trống `A6`!

---

## Chương 6: Bài tập Tracing SQL & 12 Câu hỏi Phỏng vấn Sâu

### Phần A: 4 Bài tập Tracing 2 Session PostgreSQL chạy song song

> **Cách luyện:** Che phần **Đáp án** lại, tự đoán kết quả từng dòng `S1` / `S2` trước khi đối chiếu!

#### Tình huống 1: `READ COMMITTED` vs `REPEATABLE READ` khi có bản ghi cập nhật giữa chừng
Bảng `account(id=1, balance=100)`. Chạy 2 lần thí nghiệm: **(a)** cả 2 session dùng `READ COMMITTED`; **(b)** cả 2 session dùng `REPEATABLE READ`.
```sql
-- T1 (Session 1)                               -- T2 (Session 2)
BEGIN;                                          BEGIN;
SELECT balance FROM account WHERE id = 1; --(1)
                                                UPDATE account SET balance = 200 WHERE id = 1;
                                                COMMIT;
SELECT balance FROM account WHERE id = 1; --(2)
COMMIT;
```
<details>
<summary><b>Đáp án Tình huống 1</b></summary>

- **(a) Ở `READ COMMITTED`:** `(1)` trả về **`100`**, `(2)` trả về **`200`** (Non-Repeatable Read), vì ở `READ COMMITTED`, PostgreSQL chụp một **Snapshot mới cho mỗi câu lệnh SQL**.
- **(b) Ở `REPEATABLE READ`:** `(1)` trả về **`100`**, `(2)` vẫn trả về **`100`**, vì ở `REPEATABLE READ`, PostgreSQL chỉ chụp **Snapshot duy nhất tại câu lệnh đầu tiên của transaction** và giữ nguyên snapshot đó tới lúc `COMMIT`.

</details>

#### Tình huống 2: Cú sốc `concurrent update` trên PostgreSQL ở `REPEATABLE READ`
Bảng `account(id=1, balance=100)`.
```sql
-- T1 (Session 1 - REPEATABLE READ)             -- T2 (Session 2 - REPEATABLE READ)
BEGIN ISOLATION LEVEL REPEATABLE READ;          BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT balance FROM account WHERE id = 1; --100 SELECT balance FROM account WHERE id = 1; --100
                                                UPDATE account SET balance = balance - 30 WHERE id = 1;
                                                COMMIT;
UPDATE account SET balance = balance - 20 WHERE id = 1; -- ??? Điều gì xảy ra ở đây?
```
<details>
<summary><b>Đáp án Tình huống 2</b></summary>

- Lệnh `UPDATE` của Session 1 **THẤT BẠI NGAY LẬP TỨC** với lỗi:
  `ERROR: could not serialize access due to concurrent update` (SQLSTATE `40001`).
- **Giải thích:** Khi Session 1 cố sửa dòng `id=1`, PostgreSQL phát hiện phiên bản tuple mà snapshot của Session 1 nhìn thấy (`balance=100`) đã bị thay đổi bởi một transaction (`T2`) commit sau snapshot của `T1`. Ở `REPEATABLE READ`, PostgreSQL **cấm** dùng lại phiên bản mới để tránh trộn lẫn 2 thế giới snapshot → buộc abort để ứng dụng retry.
- *(So sánh: Nếu 2 session chạy ở `READ COMMITTED`, lệnh `UPDATE` của `T1` thành công và trừ tiếp trên `70` thành `50`; còn nếu chạy trên MySQL `REPEATABLE READ`, `T1` cũng **không lỗi** mà tự đọc `70` rồi trừ thành `50`!)*

</details>

#### Tình huống 3: `FOR UPDATE` vs `FOR UPDATE SKIP LOCKED` trên `outbox_event`
Bảng `outbox_event` có 4 dòng `id = 1, 2, 3, 4` (`published_at IS NULL`, `created_at` tăng dần).
```sql
-- T1 (Pod 1)                                   -- T2 (Pod 2)
BEGIN;                                          BEGIN;
SELECT id FROM outbox_event
 WHERE published_at IS NULL
 ORDER BY created_at LIMIT 2
 FOR UPDATE SKIP LOCKED; -- (A)
                                                SELECT id FROM outbox_event
                                                 WHERE published_at IS NULL
                                                 ORDER BY created_at LIMIT 2
                                                 FOR UPDATE SKIP LOCKED; -- (B)
                                                -- (Nếu T2 KHÔNG có SKIP LOCKED mà chỉ FOR UPDATE thì sao? -- C)
```
<details>
<summary><b>Đáp án Tình huống 3</b></summary>

- **(A):** Pod 1 nhận ngay `[1, 2]` và khóa 2 dòng này.
- **(B):** Pod 2 **không bị chờ**, bỏ qua dòng `1, 2` đang bị khóa, nhận ngay **`[3, 4]`** và khóa chúng.
- **(C) Nếu T2 chỉ dùng `FOR UPDATE` (bỏ `SKIP LOCKED`):** Pod 2 **đứng im chờ** Pod 1. Khi Pod 1 `UPDATE published_at = now()` cho dòng `1, 2` rồi `COMMIT`, Pod 2 tỉnh dậy, đánh giá lại `WHERE published_at IS NULL` thấy dòng `1, 2` không còn thỏa mãn nữa → trả về **0 dòng** (hoặc phải quét lại tùy kế hoạch thực thi, nhưng đã mất trắng toàn bộ thời gian chờ Pod 1!).

</details>

#### Tình huống 4: `FOR UPDATE` vs `FOR NO KEY UPDATE` khi bảng con `INSERT` khóa ngoại
Bảng cha `booking(id=1, status='PENDING')`. Bảng con `booking_seat(id, booking_id REFERENCES booking(id), seat_code)`.
```sql
-- T1 (Session 1)                               -- T2 (Session 2)
BEGIN;                                          BEGIN;
-- Trường hợp (a):
SELECT * FROM booking WHERE id = 1 FOR UPDATE;
-- Trường hợp (b):
-- SELECT * FROM booking WHERE id = 1 FOR NO KEY UPDATE;
                                                INSERT INTO booking_seat(booking_id, seat_code)
                                                VALUES (1, 'A5'); -- Có bị block không?
```
<details>
<summary><b>Đáp án Tình huống 4</b></summary>

- Khi T2 `INSERT` vào `booking_seat` với `booking_id = 1`, PostgreSQL tự động lấy khóa **`FOR KEY SHARE`** trên dòng `booking(id=1)` để kiểm tra toàn vẹn khóa ngoại.
- **Trường hợp (a) (`FOR UPDATE`):** T2 **BỊ BLOCK** cho tới khi T1 `COMMIT`/`ROLLBACK`, vì `FOR KEY SHARE` xung đột với `FOR UPDATE`!
- **Trường hợp (b) (`FOR NO KEY UPDATE`):** T2 **CHẠY NGAY KHÔNG BỊ BLOCK**, vì `FOR NO KEY UPDATE` cam kết không sửa PK/Unique Key và không xóa dòng nên tương thích hoàn toàn với `FOR KEY SHARE`!

</details>

---

### Phần B: 12 Câu hỏi Phỏng vấn Sâu (Kèm Câu hỏi Vặn Follow-up & Đáp án Chuẩn)

#### Câu 1: Tại sao `UPDATE` trong PostgreSQL lại tốn chi phí hơn bạn nghĩ và gây ra vấn đề gì cho Index?
- **Đáp án chuẩn:** Vì MVCC của PostgreSQL không ghi đè tại chỗ mà tạo một **tuple mới** ở tọa độ `ctid` mới. Điều này tạo ra Dead Tuple (cần `VACUUM`) và nghiêm trọng hơn là **Write Amplification trên Index**: nếu bảng có 5 cái index, kể cả bạn chỉ sửa 1 cột không có index, về lý thuyết cả 5 index đều phải thêm entry trỏ vào `ctid` mới — *trừ khi* tối ưu hóa **HOT (Heap-Only Tuple)** được kích hoạt.
- **Follow-up:** *HOT Update hoạt động khi nào và cách tối ưu `fillfactor` để kích hoạt HOT?*
  - **Trả lời:** HOT chỉ kích hoạt khi (1) **không có cột nào nằm trong bất kỳ index nào bị sửa đổi**, VÀ (2) **còn đủ chỗ trống trên chính Heap Page 8KB đó** để đặt tuple mới. Khi đó PostgreSQL nối chuỗi `ctid` trong cùng trang mà không cần đụng tới bất kỳ index nào! Với bảng bị update cột trạng thái liên tục (như `booking` hay `outbox_event`), có thể đặt `ALTER TABLE ... SET (fillfactor = 80)` để chừa sẵn 20% trống trên mỗi trang cho HOT Update.

#### Câu 2: `VACUUM` và `VACUUM FULL` khác nhau thế nào? Trên production bảng bị bloat 50GB thì xử lý ra sao?
- **Đáp án chuẩn:** `VACUUM` chỉ đánh dấu vùng dead tuple để PostgreSQL tái sử dụng nội bộ, không khóa đọc/ghi thường và gần như không trả dung lượng về OS. `VACUUM FULL` viết lại toàn bộ bảng sang file mới và trả dung lượng về OS, nhưng giữ khóa **`ACCESS EXCLUSIVE`** làm downtime toàn bộ bảng đó!
- **Follow-up:** *Vậy làm sao thu gọn bảng 50GB trên Production mà không downtime?*
  - **Trả lời:** Dùng **`pg_repack`** (tạo bảng shadow mới, ghi log thay đổi qua trigger trong lúc copy dữ liệu, rồi chỉ lấy `ACCESS EXCLUSIVE` trong vài mili-giây cuối cùng để hoán đổi tên bảng). Song song đó điều chỉnh `autovacuum_vacuum_scale_factor` xuống thấp hơn (ví dụ `0.01–0.05`) để tránh bloat tái diễn.

#### Câu 3: Một giao dịch bị "quên" (`idle in transaction`) suốt 6 tiếng trên PostgreSQL sẽ gây ra hậu quả dây chuyền nào?
- **Đáp án chuẩn:** Hai thảm họa lớn: (1) Nếu giao dịch đó đã từng chạy `SELECT` (nhất là ở `REPEATABLE READ`), snapshot của nó giữ ghim **`xmin` horizon** toàn cục → `autovacuum` **không thể dọn bất kỳ Dead Tuple nào phát sinh sau thời điểm đó trên TOÀN BỘ database**, gây Table Bloat bùng nổ và kéo chậm mọi query! (2) Chiếm giữ connection trong HikariCP và giữ mọi lock đã lấy.
- **Follow-up:** *Cách phòng vệ ở tầng cấu hình PostgreSQL?*
  - **Trả lời:** Luôn bật `idle_in_transaction_session_timeout` (ví dụ `'30s'` hoặc `'60s'`) trong `postgresql.conf` để PostgreSQL tự ngắt các session treo quá lâu, kết hợp `statement_timeout`.

#### Câu 4: Tại sao PostgreSQL mặc định là `READ COMMITTED`, còn MySQL InnoDB lại là `REPEATABLE READ`?
- **Đáp án chuẩn:** Ở PostgreSQL, `REPEATABLE READ` là Snapshot Isolation thực thụ nhưng lại ném lỗi serialization (`40001`) khi 2 giao dịch cùng sửa 1 dòng — buộc ứng dụng phải viết vòng lặp retry khắp nơi. Vì vậy PG chọn `READ COMMITTED` làm mặc định để thân thiện với ứng dụng web thông thường, và yêu cầu dev chủ động dùng lock/`@Version`/isolation cao hơn ở nơi cần. Ngược lại, MySQL InnoDB ban đầu chọn `REPEATABLE READ` (kèm Gap Locks) phần lớn vì lịch sử **Statement-Based Replication** cần thứ tự ổn định để replica không bị lệch dữ liệu.
- **Follow-up:** *Ở mức `REPEATABLE READ`, PostgreSQL có bị Phantom Read không? Có bị Write Skew không?*
  - **Trả lời:** **Không** bị Phantom Read (mạnh hơn chuẩn ANSI SQL), nhưng **VẪN bị Write Skew**, vì Snapshot Isolation chỉ kiểm tra xung đột Write–Write trên cùng tuple chứ không kiểm tra phụ thuộc Read–Write chéo dòng.

#### Câu 5: Tại sao `Booking.java` dùng `@Version` (Optimistic Lock) thay vì `SELECT ... FOR UPDATE` (Pessimistic Lock)?
- **Đáp án chuẩn:** Trong `cinema-booking`, mỗi dòng `booking` đại diện cho 1 đơn hàng của 1 người dùng — xác suất xung đột cực thấp (chỉ xảy ra ở mép biên giây thứ 600 giữa `BookingExpiryJob` và webhook `PaymentSucceeded`, hoặc user double-click cancel). `@Version` không giữ DB lock, không tăng nguy cơ deadlock, chi phí bằng 0 trong 99.99% trường hợp, và ngăn chặn tuyệt đối Lost Update khi cuộc đua xảy ra.
- **Follow-up:** *Nếu 1.000 người cùng mua 1 món hàng flash-sale chỉ còn 5 cái (cùng trừ cột `stock` trên 1 dòng `product`), có nên dùng `@Version` không?*
  - **Trả lời:** **Không nên!** Xung đột quá dày đặc sẽ làm 999 request thất bại `ObjectOptimisticLockingFailureException` và retry liên tục (livelock / lãng phí DB CPU). Thay vào đó dùng **Atomic Conditional Update** (`UPDATE product SET stock = stock - 1 WHERE id = ? AND stock > 0`), hoặc Pessimistic Lock `FOR UPDATE` có `lock_timeout`, hoặc đẩy bộ đếm sang **Redis Lua** `DECR` trước rồi đồng bộ bất đồng bộ.

#### Câu 6: Trong `BookingSagaService.java`, tại sao lại tách thành 2 class `BookingSagaService` (không `@Transactional`) và `BookingSagaTxService` (`@Transactional`)?
- **Đáp án chuẩn:** Hai lý do kinh điển của Spring AOP + PostgreSQL: (1) Nếu tự gọi method `@Transactional` trong cùng 1 class (`this.compensate...`), Spring Proxy sẽ bị bypass! (2) Trong PostgreSQL, khi một câu lệnh SQL ném lỗi (như vi phạm `UNIQUE` trên `sold_seat`), **toàn bộ Transaction hiện tại lập tức rơi vào trạng thái `aborted`** (`current transaction is aborted, commands ignored until end of transaction block`). Không thể catch exception rồi tiếp tục query trong cùng transaction đó được! Phải để Tx 1 rollback hoàn toàn ở biên ngoài `BookingSagaService`, rồi mới mở một Tx 2 sạch sẽ để chạy `compensateSoldSeatConflict`.
- **Follow-up:** *Còn một lợi ích ẩn của việc rollback Tx 1 liên quan tới `InboxGuard` là gì?*
  - **Trả lời:** Lệnh `inboxGuard.markProcessed(eventId)` nằm trong Tx 1 cũng được rollback theo! Nhờ vậy khi Tx 2 `compensateSoldSeatConflict` chạy, nó mới vượt qua được kiểm tra `inboxGuard.markProcessed(eventId)` để ghi lại event bù trừ và không bị nuốt mất như duplicate.

#### Câu 7: Giải thích `SELECT ... FOR UPDATE SKIP LOCKED` trong `OutboxRelay.java` và điểm yếu của nó khi scale lớn.
- **Đáp án chuẩn:** `SKIP LOCKED` cho phép nhiều pod K8s cùng poll bảng `outbox_event`, mỗi pod khóa một lô riêng biệt mà không chờ nhau và không xử lý trùng song song.
- **Follow-up:** *Khi bảng `outbox_event` phình lên 5 triệu dòng đã gửi (`published_at IS NOT NULL`) và 500 dòng chưa gửi, câu `SELECT_BATCH` trong `OutboxRelay.java` cần loại Index nào để không bị chậm?*
  - **Trả lời:** Cần một **Partial Index**: `CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;`. Index này siêu nhỏ vì chỉ chứa vài trăm dòng chưa gửi (dù bảng có 5 triệu dòng!), và khớp hoàn hảo với `WHERE published_at IS NULL ORDER BY created_at`. Kết hợp job `cleanup()` xóa định kỳ để tránh bloat.

#### Câu 8: Trong `OutboxRelay.java`, chuyện gì xảy ra nếu Kafka nhận được message nhưng ngay sau đó Database rớt mạng trước khi `COMMIT`?
- **Đáp án chuẩn:** Giao dịch DB bị rollback nên `published_at` vẫn là `NULL`. Lần poll 500ms sau, `OutboxRelay` sẽ gửi lại đúng event đó lên Kafka lần thứ 2 → đây là ngữ nghĩa **At-Least-Once Delivery** (gửi ít nhất 1 lần).
- **Follow-up:** *Làm sao hệ thống đảm bảo không bị trừ tiền 2 lần hoặc gửi 2 email khi xảy ra duplicate?*
  - **Trả lời:** Consumer thiết kế **Idempotent** bằng mẫu **Transactional Inbox** (`InboxGuard` — bảng `processed_event` với khóa chính `event_id`): việc kiểm tra & chèn `event_id` nằm trong **cùng 1 DB transaction** với logic cập nhật nghiệp vụ (`BookingSagaTxService`), đạt được **Effectively-Once** (xử lý tác động đúng 1 lần).

#### Câu 9: Tại sao trong `BookingExpiryService.java` lại dùng `TransactionSynchronizationManager.registerSynchronization(afterCommit)` thay vì gọi Redis ngay trong hàm `@Transactional`?
- **Đáp án chuẩn:** Vì Redis và PostgreSQL không tham gia chung 1 giao dịch 2PC. Nếu gọi `seatHoldStore.releaseSeats()` trước khi PostgreSQL `COMMIT`, rồi lúc `COMMIT` (hoặc `flush`) lại gặp lỗi (`OptimisticLockingFailureException`, DB failover, mất mạng), thì PostgreSQL rollback (đơn vẫn `PENDING` hoặc thực tế vừa bị `CONFIRMED`), nhưng ghế trên Redis đã bị xóa nhầm → gây lệch trạng thái nghiêm trọng! Đưa vào `afterCommit()` đảm bảo chỉ tác động ra bên ngoài (Redis, WebSocket, Metrics) khi DB đã chắc chắn lưu bền vững.
- **Follow-up:** *Nếu DB `COMMIT` thành công rồi, nhưng Pod bị `OOMKilled` đúng ngay trước khi chạy `afterCommit()` thì sao?*
  - **Trả lời:** Với `BookingExpiryService`, key Redis vốn có **TTL tự động hết hạn (`EX 600`)**, nên dù `releaseSeats` không chạy được thì ghế vẫn tự mở lại ngay khi TTL chạm 0! Còn với `BookingConfirmed`, dữ liệu nguồn sự thật (Source of Truth) là bảng `sold_seat` trong PostgreSQL — cache `seat:sold:{showtimeId}` luôn có thể rebuild từ DB và `UNIQUE` constraint luôn bảo vệ.

#### Câu 10: Phân biệt `Booking` có `@Version` nhưng tại sao vẫn cần `sold_seat` có `UNIQUE(showtime_id, seat_code)`?
- **Đáp án chuẩn:** `@Version` chỉ bảo vệ **tranh chấp trên cùng 1 thực thể (1 dòng `booking`)**, ví dụ 2 luồng cùng sửa đơn `B1`. Nhưng nếu vì lỗi Redis failover mà hệ thống sinh ra **2 đơn khác nhau (`B1` và `B2`)** cùng trỏ tới ghế `A5` của suất chiếu `99`, thì `B1` sửa dòng `B1` (`version 0→1`), `B2` sửa dòng `B2` (`version 0→1`) — `@Version` hoàn toàn không xung đột (đây chính là dạng **Write Skew**!). Chỉ có `UNIQUE(showtime_id, seat_code)` trên `sold_seat` mới khóa chéo được 2 đơn khác nhau lại ở tầng DB.
- **Follow-up:** *PostgreSQL thực thi `UNIQUE` constraint như thế nào khi 2 transaction đồng thời `INSERT` cùng `(99, 'A5')` mà cả 2 đều chưa `COMMIT`?*
  - **Trả lời:** Khi Tx 1 `INSERT` `(99, 'A5')` (chưa commit), nó đã ghi entry vào B-Tree Unique Index. Khi Tx 2 `INSERT` cùng `(99, 'A5')`, PostgreSQL thấy key trùng có `xmin` của Tx 1 đang chạy → **Tx 2 sẽ bị BLOCK chờ trên Transaction ID của Tx 1**! Nếu Tx 1 `COMMIT`, Tx 2 lập tức nhận lỗi `unique_violation` (`23505`). Nếu Tx 1 `ROLLBACK`, Tx 2 được phép `INSERT` thành công!

#### Câu 11: Deadlock trên PostgreSQL xảy ra như thế nào, khác gì Lock Timeout, và cách điều tra trên Production?
- **Đáp án chuẩn:** **Deadlock** là chu trình chờ khóa khép kín ($A \to B \to A$), không bao giờ tự thoát nếu không có trọng tài; PostgreSQL đợi hết `deadlock_timeout` (mặc định 1s) rồi tự động hủy 1 nạn nhân (SQLSTATE `40P01`). **Lock Timeout** chỉ là một giao dịch chờ một giao dịch khác (có thể không có chu trình, ví dụ đang chạy query nặng hoặc `VACUUM FULL`) quá thời gian cho phép (SQLSTATE `55P03`).
- **Follow-up:** *Trên Production có báo alert Deadlock xảy ra lúc 2h sáng, bạn tìm thủ phạm bằng cách nào?*
  - **Trả lời:** Bật `log_lock_waits = on` trong `postgresql.conf`. Khi Deadlock xảy ra, PostgreSQL tự động ghi đầy đủ 2 câu SQL đang khóa chéo nhau, PID, loại lock và dòng liên quan vào log server. Nếu lock đang treo live, truy vấn view `pg_locks` join `pg_stat_activity` (dùng hàm `pg_blocking_pids(pid)`) để tìm ngay "root blocker".

#### Câu 12: Khi nào bạn thực sự chọn `SERIALIZABLE` Isolation trong PostgreSQL, và cái giá phải trả là gì?
- **Đáp án chuẩn:** Chỉ chọn `SERIALIZABLE` khi có **bất biến nghiệp vụ phức tạp trải dài trên nhiều dòng/nhiều bảng** mà không thể biểu diễn bằng `UNIQUE`/`EXCLUDE` constraint hay khóa 1 dòng cha đơn giản (ví dụ: tổng hạn mức tín dụng của cả nhóm tài khoản phụ không được vượt hạn mức tổng, hoặc lịch trực tối thiểu $K$ bác sĩ).
- **Follow-up:** *Cái giá phải trả khi dùng `SERIALIZABLE` trên PostgreSQL là gì?*
  - **Trả lời:** (1) Mọi giao dịch liên quan tới bất biến đó **đều phải** chạy ở `SERIALIZABLE` (nếu 1 bên chạy `READ COMMITTED`, SSI không bảo vệ được!). (2) Tỷ lệ lỗi **false-positive serialization failure (`40001`)** có thể cao do SSI nâng cấp predicate lock lên mức page/table khi bộ nhớ `max_pred_locks_per_transaction` đầy → bắt buộc tầng app phải có cơ chế retry idempotent đầy đủ. (3) Không hỗ trợ trên Read Replica (chỉ trên Primary) và tốn thêm bộ nhớ/CPU theo dõi `SIREAD` locks.

---

### Checklist Tự Kiểm tra Trước Phỏng Vấn (5 phút ôn nhanh)
- [ ] Giải thích trôi chảy `xmin`/`xmax`, tại sao `UPDATE = DELETE + INSERT`, và sự khác biệt giữa `VACUUM`, `autovacuum`, `VACUUM FULL`, `pg_repack`.
- [ ] Vẽ lại được bảng timeline **Lost Update** và **Write Skew**; giải thích tại sao `REPEATABLE READ` trên Postgres không chặn được Write Skew.
- [ ] So sánh rành mạch **PostgreSQL vs MySQL InnoDB** (Default isolation, Heap vs Undo Log, Gap Lock, `concurrent update` error `40001`).
- [ ] Giải thích chính xác SQL của `@Version`, khi nào retry / khi nào skip (dẫn chứng `BookingExpiryJob` vs `BookingSagaTxService`).
- [ ] Vẽ được luồng **3 Pod + `FOR UPDATE SKIP LOCKED`** của `OutboxRelay.java` và **Phòng thủ 3 lớp** (Redis Lua → `@Version` → `sold_seat UNIQUE` + Saga Refund).
