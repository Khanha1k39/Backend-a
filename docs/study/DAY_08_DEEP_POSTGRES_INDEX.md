# NGÀY 8 — PostgreSQL Index Từ Con Số 0 Đến Chiều Sâu Production (B-Tree, Composite, Partial, Covering, GIN & Vận Hành)

> **Thời lượng đọc & nghiền ngẫm:** Trọn **1 ngày (6 – 8 tiếng)** — chia làm 4 block (mỗi block 1.5 – 2 tiếng).
> **Dành cho ai?** Dù bạn **chưa từng đụng vào tối ưu Database bao giờ (0 kinh nghiệm)**, bài viết này vẫn giải thích mọi khái niệm khó bằng hình ảnh đời thường trước khi đi thẳng xuống **bên trong PostgreSQL 16** — đủ chiều sâu để bạn tự tin chinh phục buổi **phỏng vấn Backend Spring Boot 2 năm kinh nghiệm**.
>
> **4 file SQL thật trong repo `cinema-booking` mở đọc song song:**
> - `cinema-service/src/main/resources/db/migration/V1__init.sql`
> - `booking-service/src/main/resources/db/migration/V1__init.sql`
> - `movie-service/src/main/resources/db/migration/V1__init.sql`
> - `payment-service/src/main/resources/db/migration/V1__init.sql`

---

## Lịch học gợi ý trong 1 ngày (6 – 8 tiếng)
- **Block 1 (1.5 – 2 tiếng):** Chương 1 & 2 — Dữ liệu thực sự nằm trên ổ đĩa thế nào (*Heap & Trang 8 KB*) và giải phẫu tận ruột **B-Tree Index**.
- **Block 2 (1.5 – 2 tiếng):** Chương 3 & 4 — **Composite Index** (quy tắc vàng `Leftmost Prefix`) và **4 "Vũ khí" Index nâng cao** của PostgreSQL gắn thẳng vào `cinema-booking`.
- **Block 3 (1.5 – 2 tiếng):** Chương 5 & 6 — Các loại Index ngoài B-Tree (**GIN, Hash, BRIN**) và **7 cái bẫy** khiến Index có sẵn mà PostgreSQL vẫn "bơ" không dùng.
- **Block 4 (1.5 – 2 tiếng):** Chương 7 & 8 — **Bảo trì Index trên Production** (`CONCURRENTLY`, Index thừa, Bloat) + **4 bài tập thực hành thiết kế Index** + **10 câu hỏi phỏng vấn chuẩn 30 giây**.

---

# CHƯƠNG 1: Dữ liệu nằm trên ổ đĩa kiểu gì? (Heap & Trang 8 KB)

Nhiều người mới học SQL cứ tưởng một bảng (table) trong Database giống như một file Excel dài vô tận chạy thẳng từ dòng 1 đến dòng 10.000.000. Thực tế **KHÔNG PHẢI VẬY**. Hiểu đúng cách PostgreSQL cất dữ liệu trên ổ đĩa là chìa khóa để hiểu *vì sao Index sinh ra*.

## 🎈 1.1 Hiểu bình dân (0 kinh nghiệm cũng hiểu ngay)

Hãy tưởng tượng bảng `booking` (chứa 1 triệu đơn đặt vé) là **một cuốn sách dày 10.000 trang** — gọi là **Heap** (tạm dịch: *đống hồ sơ gốc*).

- Mỗi **tờ giấy** trong cuốn sách có diện tích cố định, chứa được khoảng 50–100 dòng đơn đặt vé. Trong PostgreSQL, mỗi "tờ giấy" đó nặng đúng **8 KB** và được gọi là một **Page** (hay **Block**).
- Các dòng dữ liệu mới (`INSERT`) được viết nối tiếp vào **bất kỳ tờ giấy nào còn chỗ trống**, **KHÔNG sắp xếp theo thứ tự** tên khách hay ngày đặt! Giống như nhân viên rạp chiếu phim cứ có đơn mới là kẹp đại vào tập hồ sơ.
- Bây giờ khách hàng hỏi: *"Tìm giúp tôi đơn đặt vé có mã `ticket_code = 'TK-9981'`"*. Bạn có 2 cách:
  1. **Không có mục lục → Đọc tuần tự (`Seq Scan`):** Bạn mở **Trang 1**, dò từng dòng; không thấy → lật **Trang 2**, dò tiếp... đến tận **Trang 10.000**. Cực kỳ tốn sức!
  2. **Có trang mục lục ở cuối sách → Tra mục lục (`Index Scan`):** Mục lục xếp sẵn theo bảng chữ cái `A → Z`. Bạn tra chữ `TK-9981`, mục lục chỉ ngay: **"Nằm ở Trang 4.120, dòng số 7"**. Bạn lật thẳng 1 phát đến Trang 4.120 lấy hồ sơ. Xong trong chớp mắt!

```text
  KHÔNG CÓ INDEX (Seq Scan: lật đủ 10.000 tờ)         CÓ INDEX (Index Scan: lật 4 tờ!)
  ===========================================         =================================
  [Trang 0] đọc hết -> ko thấy                        [Mục lục A..Z] tra 'TK-9981'
  [Trang 1] đọc hết -> ko thấy                                │
  [Trang 2] đọc hết -> ko thấy                                │ ghi rõ tọa độ: (Trang 4120, dòng 7)
     ... (lật mỏi tay 9.997 trang!)                           ▼
  [Trang 4120] thấy ở dòng 7!                         [Trang 4120] -> lấy thẳng dòng 7! XONG!
     ... (lật nốt tới Trang 9999 nếu ko UNIQUE)
```

## ⚙️ 1.2 Bên trong PostgreSQL thực sự chạy thế nào (chiều sâu 2 năm KN)

- **Đơn vị đọc/ghi ổ đĩa là Page 8 KB (`8192 bytes`):** Dù bạn chỉ muốn đọc **1 dòng** (nặng 200 bytes), hệ điều hành và PostgreSQL vẫn phải kéo trọn **1 Page 8 KB** từ đĩa (SSD/HDD) lên bộ nhớ RAM (`shared_buffers`). Vì vậy, tối ưu tốc độ DB bản chất là **giảm số Page 8 KB phải đọc**.
- **Địa chỉ vật lý `ctid` (Tuple ID):** Mỗi dòng (row/tuple) nằm trong Heap đều có một "tọa độ nhà" ẩn tên là `ctid` có dạng `(page_number, item_offset)`. Ví dụ `ctid = (4120, 7)` nghĩa là **Page số 4120, vị trí dòng thứ 7** trên Page đó. Bạn hoàn toàn có thể chạy `SELECT ctid, id, ticket_code FROM booking LIMIT 5;` để nhìn thấy nó bằng mắt thường!
- **Chi phí `Seq Scan` vs `Index Scan`:**
  - `Seq Scan` đọc liên tiếp từng Page từ đầu đến cuối bảng (Sequential I/O — tốc độ đọc đĩa nối tiếp khá nhanh, có ích khi bạn cần lấy phần lớn bảng, ví dụ > 15–20% số dòng).
  - `Index Scan` đi qua Index lấy ra danh sách `ctid`, sau đó nhảy cóc tới từng Heap Page tương ứng (Random I/O) để lấy đủ các cột (`SELECT *`). Nếu chỉ cần lấy vài dòng trong vài triệu dòng, `Index Scan` nhanh hơn `Seq Scan` **từ hàng trăm đến hàng chục nghìn lần**.

## 💻 1.3 Nhìn thẳng vào code dự án `cinema-booking`

Mở `booking-service/src/main/resources/db/migration/V1__init.sql` (dòng 2–21):
```sql
CREATE TABLE booking (
    id           UUID PRIMARY KEY,           -- Tự động tạo Index cho id
    ...
    ticket_code  VARCHAR(64) UNIQUE,         -- Tự động tạo Index cho ticket_code
    ...
);
```
Khi nhân viên soát vé ở cửa rạp quét QR code, `BookingRepository.findWithSeatsByTicketCode(ticketCode)` chạy `WHERE ticket_code = ?`. Nhờ có Index tạo sẵn từ `UNIQUE`, PostgreSQL tra mục lục ra đúng `ctid` của 1 Page 8 KB chứa vé đó, thay vì lật hàng vạn trang của bảng `booking`!

---

# CHƯƠNG 2: Bên trong B-Tree Index (Loại Index dùng 95% thời gian)

Khi bạn gõ `CREATE INDEX ...` mà không nói gì thêm, PostgreSQL mặc định tạo **B-Tree Index** (viết tắt của *Balanced Tree* — Cây cân bằng, chính xác hơn là biến thể **B+Tree**). Gần như 95% các bài toán Web/Spring Boot hằng ngày đều dùng B-Tree.

## 🎈 2.1 Hiểu bình dân (0 kinh nghiệm cũng hiểu ngay)

Đừng sợ chữ "Cây" (Tree) trong tin học! Hãy tưởng tượng bạn bước vào **thư viện quốc gia chứa 10 triệu cuốn sách** xếp theo thứ tự `A → Z`, và thư viện có **3 tầng biển chỉ dẫn**:

1. **Tầng 1 — Biển ở cổng chính (`Root` — Gốc):** Chia làm 3 khu: *"A–H đi lầu 1"*, *"I–P đi lầu 2"*, *"Q–Z đi lầu 3"*.
2. **Tầng 2 — Biển đầu mỗi dãy kệ (`Branch` / `Internal` — Nhánh):** Ở lầu 2, biển ghi: *"I–K kệ 1"*, *"L–M kệ 2"*, *"N–P kệ 3"*.
3. **Tầng 3 — Nhãn trên từng ngăn kéo cuối cùng (`Leaf` — Lá):** Ở kệ 2, bạn thấy đúng thẻ ghi *"Mã phim `M-500` → Sách nằm ở Kho, Tờ 4120, dòng 7"*. Đặc biệt, các ngăn kéo tầng Lá còn được **nối dây ngang với nhau** (ngăn trước nối ngăn sau), nên nếu muốn tìm tất cả sách từ `M-500` đến `M-550`, bạn chỉ cần đi thẳng sang phải là hốt trọn, không phải quay lại cổng chính!

Vì sao gọi là **Cây cân bằng (Balanced)**? Vì dù bạn tìm chữ `A` hay chữ `Z`, số tầng biển chỉ dẫn phải đi qua **luôn bằng nhau** (ví dụ luôn đúng 3 bước). Không bao giờ có chuyện chữ `A` đi 1 bước còn chữ `Z` phải đi 500 bước!

```text
                       [ ROOT PAGE (Tầng 1 - Cổng chính) ]
                       |   ... < 500   |  500 .. 1000  |  >= 1000   |
                              /                |                \
                             ▼                 ▼                 ▼
            [ BRANCH 1 ]               [ BRANCH 2 ]               [ BRANCH 3 ]
            | <200 | 200..499 |        | 500..750 | 751..999 |    | ... |
                     |                       |
                     ▼                       ▼
     ┌─────────────────────────┐    ┌──────────────────────────┐
     │ LEAF PAGE (Tầng lá)     │◄──►│ LEAF PAGE (Tầng lá)      │  ◄── Nối 2 chiều (Doubly Linked)
     │ 495 -> ctid(12, 4)      │    │ 500 -> ctid(4120, 7) ────┼────► Nhảy thẳng tới Heap Page 4120,
     │ 498 -> ctid(89, 1)      │    │ 502 -> ctid(305, 2)      │      dòng 7 lấy full row!
     └─────────────────────────┘    └──────────────────────────┘
```

## ⚙️ 2.2 Bên trong PostgreSQL thực sự chạy thế nào (chiều sâu 2 năm KN)

### 1) Tại sao tìm 1 dòng trong 10.000.000 dòng chỉ mất 3–4 bước nhảy (`O(log N)`)?
- Mỗi nút (Root, Branch, Leaf) trong B-Tree của PostgreSQL cũng chính là **1 Page 8 KB**.
- Nếu cột khóa là `BIGINT` (8 bytes) + con trỏ sang Page con (~8 bytes), thì **1 Page 8 KB duy nhất chứa được khoảng 300–400 nhánh con** (gọi là hệ số phân nhánh *fan-out* `B ≈ 300`).
- Hãy tính thử sức mạnh của hàm logarit cơ số 300:
  - **Tầng 1 (Root):** 1 Page → trỏ tới 300 Branch Pages.
  - **Tầng 2 (Branch):** 300 Pages → trỏ tới `300 × 300 = 90.000` Leaf Pages.
  - **Tầng 3 (Leaf):** 90.000 Pages × ~300 dòng/Page ≈ **27.000.000 dòng**!
- Kết quả gây sốc: **27 triệu dòng dữ liệu, nhưng chiều cao cây chỉ là 3 tầng!** Tìm 1 dòng bất kỳ chỉ cần đọc **3 Page Index + 1 Page Heap = 4 lần đọc Page** (~0.1 ms, chưa kể Root và Branch gần như lúc nào cũng nằm sẵn trên RAM `shared_buffers`!).
- Nhờ tầng Leaf được sắp xếp sẵn và nối 2 chiều (`doubly linked list`), B-Tree xử lý cực mượt các toán tử: `=`, `<`, `<=`, `>`, `>=`, `BETWEEN`, `IN (...)`, `ORDER BY` (cả `ASC` lẫn `DESC`!), `IS NULL`, và `LIKE 'abc%'` (khớp đầu chuỗi).

### 2) Cái giá phải trả: Vì sao Index làm CHẬM `INSERT` / `UPDATE` / `DELETE`?
Nhiều bạn mới thấy Index nhanh quá liền... đánh Index lên TẤT CẢ các cột! Đó là thảm họa vì 3 lý do:
1. **Nhân bản công việc ghi (Write Amplification):** Nếu bảng `booking` có 6 Index, mỗi lần khách đặt 1 vé (`INSERT` 1 dòng), PostgreSQL không chỉ ghi vào Heap mà còn phải **cập nhật cả 6 cây B-Tree** (tìm đúng vị trí trên cây và chèn khóa mới vào) + ghi thêm nhật ký an toàn `WAL` (Write-Ahead Log).
2. **Tách trang (`Page Split`):** Giả sử Leaf Page đang chứa các khóa `[500, 502, 504, ..., 598]` đã đầy 100% (8 KB), giờ bạn `INSERT` khóa `503` vào giữa (đặc biệt hay xảy ra khi khóa chính là **UUID v4 ngẫu nhiên** như bảng `booking.id`!). PostgreSQL buộc phải:
   - Xin cấp phát **1 Leaf Page mới**,
   - Cắt đôi dữ liệu (50% ở trang cũ, 50% chép sang trang mới),
   - Cập nhật lại con trỏ trên Branch Page tầng trên.
   → Tốn CPU, tốn khóa ghi tạm, sinh ra nhiều trang chỉ đầy 50% (lãng phí dung lượng đĩa & RAM).
3. **`UPDATE` & `HOT Update` (Heap-Only Tuple):** Trong PostgreSQL, nếu bạn `UPDATE` một cột **KHÔNG** nằm trong bất kỳ Index nào (ví dụ `booking.updated_at`), PostgreSQL có thể kích hoạt tối ưu **HOT Update** — không cần sửa bất kỳ Index nào. Nhưng nếu bạn `UPDATE` cột **CÓ** Index (ví dụ `booking.status` từ `PENDING` → `CONFIRMED`), PostgreSQL mất tối ưu HOT và phải cập nhật lại mọi Index trên bảng!

> 💡 **Kinh nghiệm 2 năm KN về `UUID` vs `BIGSERIAL`:** Trong `booking-service`, `booking.id` dùng `UUID` (tốt cho phân tán, không lộ số lượng đơn hàng), còn `cinema-service` dùng `BIGSERIAL` (tăng dần tuần tự). Với `BIGSERIAL`, dữ liệu mới luôn chèn vào rìa phải cuối cùng của cây B-Tree → gần như không bị tách trang giữa chừng. Với `UUID v4` ngẫu nhiên, chèn lung tung khắp cây → nhiều `Page Split` hơn (nếu lưu hàng chục triệu dòng trên production, người ta thường nâng cấp lên **UUID v7** có timestamp ở đầu để chèn tuần tự!).

## 💻 2.3 Nhìn thẳng vào code dự án `cinema-booking`

Trong `movie-service/src/main/resources/db/migration/V1__init.sql` (dòng 31):
```sql
CREATE INDEX idx_movie_release_date ON movie (release_date DESC);
```
Khi trang chủ gọi danh sách phim mới nhất (`ORDER BY release_date DESC LIMIT 20`), PostgreSQL chỉ cần đi thẳng tới Leaf Page đầu tiên của `idx_movie_release_date` và nhặt 20 dòng đầu tiên mà **không cần tải hết toàn bộ bảng phim lên RAM để sắp xếp (Sort)**!

---

# CHƯƠNG 3: Composite Index (Index nhiều cột) & Quy tắc Vàng `Leftmost Prefix`

## 🎈 3.1 Hiểu bình dân (0 kinh nghiệm cũng hiểu ngay)

**Composite Index** (Index gộp nhiều cột) là một cuốn mục lục được sắp xếp theo **nhiều tiêu chí ưu tiên từ trái sang phải**, y hệt **cuốn danh bạ điện thoại** xếp theo 3 cột: `(Họ, Tên đệm, Tên)`:

```text
  Họ       | Tên đệm | Tên
  ---------+---------+-------
  Lê       | Minh    | Anh
  Nguyễn   | Hoàng   | Bảo
  Nguyễn   | Minh    | Anh
  Nguyễn   | Minh    | Cường
  Nguyễn   | Văn     | An
  Trần     | Thị     | Hoa
```

Hãy tự thử tra cuốn danh bạ trên trong 5 tình huống để tự ngộ ra **Quy tắc Vàng `Leftmost Prefix` (Tiền tố trái nhất)**:

1. Tìm `Họ = 'Nguyễn'` → ✅ **DÙNG ĐƯỢC!** Tất cả họ Nguyễn nằm gom thành 1 cụm liên tiếp!
2. Tìm `Họ = 'Nguyễn' AND Tên đệm = 'Minh'` → ✅ **DÙNG ĐƯỢC!** Trong cụm họ Nguyễn, tên đệm đã xếp sẵn A→Z, nên `Nguyễn Minh` cũng nằm gom 1 cụm!
3. Tìm `Họ = 'Nguyễn' AND Tên đệm = 'Minh' AND Tên = 'Anh'` → ✅ **DÙNG TUYỆT ĐỐI!**
4. Tìm `Tên = 'Anh'` (KHÔNG biết Họ!) → ❌ **BÓ TAY!** Bạn thấy đó: *Lê Minh Anh* nằm đầu sổ, *Nguyễn Minh Anh* nằm giữa sổ — tên `'Anh'` văng tung tóe khắp nơi! Muốn tìm hết người tên Anh, bạn phải đọc từ đầu đến cuối sổ!
5. Tìm `Họ = 'Nguyễn' AND Tên = 'Anh'` (bỏ qua cột giữa `Tên đệm`) → ⚠️ **DÙNG ĐƯỢC MỘT NỬA:** Chỉ dùng được phần `Họ = 'Nguyễn'` để khoanh vùng cụm họ Nguyễn, rồi phải tự lướt hết cả cụm họ Nguyễn để lọc `Tên = 'Anh'`.

### Còn quy tắc **Equality (`=`) đứng trước Range (`>`, `<`, `BETWEEN`)** thì sao?
Thử tra cuốn danh bạ với câu hỏi: *"Tìm người có `Họ >= 'Lê'` AND `Tên đệm = 'Minh'`"*.
Nhìn bảng trên: trong vùng `Họ >= 'Lê'`, thứ tự `Tên đệm` lần lượt là `Minh` (Lê), rồi nhảy sang `Hoàng` → `Minh` → `Văn` (Nguyễn), rồi nhảy sang `Thị` (Trần)... **Tên đệm KHÔNG còn xếp thứ tự liên tục nữa!** Vì ngay khi cột bên trái dùng dấu khoảng (`>`, `<`, `BETWEEN`), các cột đứng sau nó bị vỡ thứ tự sắp xếp toàn cục.

## ⚙️ 3.2 Bên trong PostgreSQL thực sự chạy thế nào (chiều sâu 2 năm KN)

Cho Composite Index `ON tbl (col_a, col_b, col_c)`:
- **Quy tắc Leftmost Prefix:** Cây B-Tree so sánh tuple theo thứ tự từ điển: so `col_a` trước; chỉ khi `col_a` **bằng nhau** mới so tiếp `col_b`; chỉ khi `(col_a, col_b)` cùng bằng nhau mới so tiếp `col_c`.
- **Quy tắc cột đứng sau Range bị "đứt phanh" (Index Seek stops at first Range):**
  - Với `WHERE col_a = 10 AND col_b > 5 AND col_c = 20`:
    - `col_a = 10` và `col_b > 5` tạo thành **1 đoạn liên tục duy nhất** trên tầng Leaf → PostgreSQL nhảy thẳng vào điểm bắt đầu (`Index Cond`) và quét liên tục.
    - `col_c = 20` **KHÔNG** thể dùng để thu hẹp điểm nhảy B-Tree! PostgreSQL vẫn phải đọc qua mọi lá có `col_a = 10 AND col_b > 5`, rồi lọc (`Filter`) lại `col_c = 20` trên các entry đã đọc (may mắn là nếu `col_c` có trong Index, Postgres lọc ngay ở tầng Index nên đỡ phải nhảy sang Heap lấy các dòng sai!).
- **Mẹo vàng khi thiết kế thứ tự cột trong Composite Index:**
  1. Đặt các cột lọc bằng dấu **`=`** (`Equality`) lên **trước** (nếu nhiều cột `=`, ưu tiên cột có độ phân biệt cao hoặc xuất hiện ở nhiều câu query hơn).
  2. Đặt cột lọc theo khoảng **`>`, `<`, `BETWEEN`** hoặc cột **`ORDER BY`** ra **sau cùng**.

## 💻 3.3 Nhìn thẳng vào code dự án `cinema-booking`

Hãy mở `cinema-service/src/main/resources/db/migration/V1__init.sql` (dòng 42–44) — đây là 3 dòng SQL kinh điển minh họa trọn vẹn Chương 3:

```sql
CREATE INDEX idx_showtime_hall_window ON showtime (hall_id, start_time, end_time);
CREATE INDEX idx_showtime_movie_start ON showtime (movie_id, start_time);
CREATE INDEX idx_showtime_start_time  ON showtime (start_time);
```

**Câu hỏi phỏng vấn kinh điển rút ra ngay từ 3 dòng trên:**

1. **Tại sao đã có `idx_showtime_movie_start (movie_id, start_time)` rồi mà `cinema-service` vẫn PHẢI tạo thêm `idx_showtime_start_time (start_time)`?**
   - Hãy mở `ShowtimeRepository.java`! Khi người dùng vào trang chi tiết 1 bộ phim cụ thể (`movieId = 5`), hệ thống chạy `WHERE movie_id = 5 AND start_time >= :from AND start_time < :to` → dùng hoàn hảo `idx_showtime_movie_start` (`=` trước, Range sau!).
   - Nhưng khi người dùng mở trang **"Tất cả lịch chiếu hôm nay"** (không chọn phim nào, `movieId == null`) hoặc hàm `existsByStartTimeAfter(Instant)` chạy `WHERE start_time >= :now`: câu SQL **KHÔNG có `movie_id`**! Theo quy tắc `Leftmost Prefix`, `idx_showtime_movie_start` bị vô hiệu hóa hoàn toàn cho truy vấn chỉ có `start_time`. Do đó bắt buộc phải có thêm `idx_showtime_start_time (start_time)`.

2. **Mổ xẻ `idx_showtime_hall_window (hall_id, start_time, end_time)`:**
   - Dùng cho `ShowtimeRepository.existsOverlapping(...)` khi Admin tạo suất chiếu mới, cần kiểm tra xem phòng chiếu `hall_id` có bị trùng giờ không:
     ```sql
     WHERE hall_id = :hallId
       AND start_time < :endTime
       AND end_time > :startTime
     ```
   - `hall_id = :hallId` (Equality) → nhảy thẳng tới đúng 1 phòng chiếu!
   - `start_time < :endTime` (Range) → quét nhanh trên B-Tree các suất chiếu bắt đầu trước giờ kết thúc dự kiến.
   - `end_time > :startTime` (cột đứng sau Range) → không thu hẹp được khoảng quét của B-Tree, **nhưng** nhờ đưa `end_time` vào Index, PostgreSQL kiểm tra luôn điều kiện `end_time > :startTime` ngay trên Leaf Page mà **không cần đụng vào Heap** (đạt `Index Only Scan`!).

3. **Mổ xẻ `idx_booking_user_created` trong `booking-service/V1__init.sql` (dòng 23):**
   ```sql
   CREATE INDEX idx_booking_user_created ON booking (user_id, created_at DESC);
   ```
   - Khớp 100% với `BookingRepository.findByUserIdOrderByCreatedAtDesc(userId)`: lọc `user_id = ?` (`=` đứng trước) và trả ra theo thứ tự `created_at DESC` có sẵn trong Leaf (không tốn bước `Sort`!).

---

# CHƯƠNG 4: 4 "Vũ Khí" Index Nâng Cao Của PostgreSQL (Gắn thẳng vào `cinema-booking`)

B-Tree thường chỉ là "nhập môn". Đây mới là 4 vũ khí làm nhà tuyển dụng gật gù khi nghe bạn chia sẻ kinh nghiệm thực chiến trên dự án `cinema-booking`.

## 4.1 Vũ khí #1: Unique Index & Cạm bẫy "Foreign Key KHÔNG tự có Index"

### 🎈 Hiểu bình dân
- **Unique Index** giống như **sổ đăng ký biển số xe**: vừa giúp tra cứu biển số siêu nhanh, vừa đóng vai trò **người gác cổng tuyệt đối** — nếu hai người cùng chạy tới đăng ký một ghế `A5` ở cùng một suất chiếu ở cùng một mili-giây, người gác cổng sẽ cho 1 người qua và chặn cứng người thứ 2 lại!
- **Foreign Key (Khóa ngoại)** giống như tờ giấy ghi chú *"Con thuộc về Bố số 10"*. Trong MySQL (InnoDB), khi bạn tạo Foreign Key, MySQL tự động tạo giùm Index cho cột đó. **Nhưng PostgreSQL thì KHÔNG!** Nếu bạn quên đánh Index lên cột khóa ngoại, mỗi lần tìm "tất cả các con của Bố số 10" hay xóa "Bố số 10", PostgreSQL phải lật tung cả bảng Con (`Seq Scan`)!

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- Mọi ràng buộc `PRIMARY KEY` và `UNIQUE` đều được PostgreSQL tự động hiện thực bằng một **Unique B-Tree Index** ngầm bên dưới. (Lưu ý thú vị: với `UNIQUE` chuẩn trên cột cho phép `NULL` như `payment.transaction_ref`, PostgreSQL cho phép lưu **nhiều giá trị `NULL`**, vì trong SQL `NULL != NULL`).
- Với `FOREIGN KEY` (`REFERENCES parent(id)`): PostgreSQL **KHÔNG** tự tạo Index ở bảng con. Hệ quả nghiêm trọng khi không có Index trên cột FK:
  1. Mọi câu `JOIN` từ bảng cha sang bảng con bị chậm (`Seq Scan` bảng con).
  2. Mọi lệnh `DELETE FROM parent WHERE id = ?` (hoặc `UPDATE parent SET id = ?`) buộc PostgreSQL phải kiểm tra xem có dòng con nào đang trỏ tới `id` đó không (`ON DELETE RESTRICT` hoặc `CASCADE`) → nếu không có Index ở bảng con, mỗi lệnh xóa 1 dòng bảng cha sẽ kích hoạt **`Seq Scan` toàn bộ bảng con**!

### 💻 Nhìn thẳng vào code dự án `cinema-booking`
Mở `booking-service/src/main/resources/db/migration/V1__init.sql` (dòng 38–46):
```sql
-- Database-level last line of defense against double-selling a seat
CREATE TABLE sold_seat (
    id          BIGSERIAL PRIMARY KEY,
    showtime_id BIGINT NOT NULL,
    seat_code   VARCHAR(16) NOT NULL,
    booking_id  UUID NOT NULL REFERENCES booking(id),
    sold_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)
);
```
Nhìn kỹ 2 chi tiết đắt giá ở ngay bảng `sold_seat` này:
1. **`uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)`:** Dù Redis lock có trục trặc hay 2 request vượt qua tầng Java cùng lúc, Unique Index này là **tuyến phòng thủ cuối cùng ở tầng Database** đảm bảo 100% không bao giờ bán trùng ghế!
2. **Phát hiện thực chiến ngay trong repo:** Cột `booking_id UUID NOT NULL REFERENCES booking(id)` là Foreign Key nhưng **chưa có Index riêng trên `sold_seat(booking_id)`**! Hiện tại hệ thống không xóa cứng `booking` nên chưa gặp sự cố, nhưng nếu sau này cần query *"tìm các ghế đã bán của `booking_id = X`"* hoặc chạy job dọn dẹp (`DELETE FROM booking`), ta sẽ phải bổ sung `CREATE INDEX idx_sold_seat_booking_id ON sold_seat(booking_id)`! (Ngược lại, tác giả repo đã nhớ đánh `idx_hall_cinema_id`, `idx_seat_hall_id`, `idx_booking_seat_booking_id` cho các FK ở các bảng khác).

---

## 4.2 Vũ khí #2: Partial Index (Index bán phần — Tuyệt chiêu tiết kiệm 99% dung lượng!)

### 🎈 Hiểu bình dân
Giả sử công ty rạp chiếu phim đã vận hành 3 năm và có **10.000.000 sự kiện** trong bảng `outbox_event`. Trong đó:
- **9.999.950 sự kiện** đã gửi lên Kafka thành công (`published_at IS NOT NULL`) — coi như đồ lịch sử, không bao giờ worker đụng tới nữa.
- Chỉ có đúng **50 sự kiện** đang chờ gửi (`published_at IS NULL`).

Nếu bạn tạo Index bình thường cho cả 10 triệu dòng, bạn đang in ra **một quyển mục lục dày 50 trang (thậm chí cả trăm MB)** chỉ để tra cứu 50 dòng đang nằm ở cuối!
Còn **Partial Index** (Index có thêm mệnh đề `WHERE`) giống như việc bạn chỉ dán **1 tờ giấy note 1 trang** ngay trên màn hình máy tính, chỉ ghi duy nhất 50 sự kiện *chưa gửi*. Sự kiện nào gửi xong (`published_at` có giá trị) → tự động gạch khỏi tờ giấy note!

```text
  B-Tree THƯỜNG (index 100% bảng)          PARTIAL INDEX (WHERE published_at IS NULL)
  ===============================          ==========================================
  [ 10.000.000 mục ]  (~300 MB)            [ 50 mục ]  (~16 KB - chỉ 2 tờ Page 8 KB!)
  - Chiếm RAM shared_buffers               - Nằm gọn 100% trong RAM, nhanh như điện!
  - Ghi/cập nhật chậm                      - Sửa/xóa dòng đã publish KHÔNG đụng tới Index!
```

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- Cú pháp: `CREATE INDEX <name> ON <table> (<cols>) WHERE <condition>;`
- **Điều kiện bắt buộc để Query Planner chịu dùng Partial Index:** Câu `SELECT` của bạn **BẮT BUỘC phải chứa điều kiện `WHERE` khớp (hoặc chặt hơn)** điều kiện của Partial Index. Ví dụ Index có `WHERE status = 'PENDING'`, mà query chỉ viết `WHERE expires_at < now()` (quên mất `status = 'PENDING'`) thì PostgreSQL sẽ **KHÔNG DÁM DÙNG** Index đó vì sợ thiếu các dòng `CONFIRMED`/`CANCELLED`!

### 💻 Nhìn thẳng vào code dự án `cinema-booking`
Dự án của chúng ta dùng Partial Index **cực kỳ chuẩn mực** ở 2 chỗ trọng yếu trong `booking-service/V1__init.sql` (và lặp lại ở `payment-service/V1__init.sql`):

1. **Outbox Poller (dòng 61 `booking-service/V1__init.sql` & dòng 47 `payment-service/V1__init.sql`):**
   ```sql
   CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;
   ```
   Cứ mỗi vài trăm mili-giây, Outbox Worker lại query `WHERE published_at IS NULL ORDER BY created_at ASC LIMIT 100`. Nhờ Partial Index, bảng `outbox_event` dù phình lên hàng chục triệu dòng, Index vẫn chỉ nặng vài chục KB!

2. **Job hủy đơn giữ ghế quá hạn (dòng 24 `booking-service/V1__init.sql`):**
   ```sql
   CREATE INDEX idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING';
   ```
   99% đơn `booking` trong lịch sử đã ở trạng thái `CONFIRMED`, `EXPIRED`, hoặc `CANCELLED` — chỉ có vài chục đến vài trăm đơn đang `PENDING` ở một thời điểm. `BookingRepository.findExpiredPendingIds(...)` viết đúng `WHERE b.status = 'PENDING' AND b.expires_at < :now ORDER BY b.expires_at ASC` → khớp 100% với Partial Index!
   *(Góc nhìn nâng cao: Vì điều kiện `WHERE status = 'PENDING'` đã đảm bảo mọi dòng trong Index đều có `status = 'PENDING'`, nên thực tế chỉ cần `ON booking (expires_at) WHERE status = 'PENDING'` là đã đủ nhỏ gọn hơn nữa mà vẫn dùng được khi query có `WHERE status = 'PENDING' AND expires_at < :now`!)*

---

## 4.3 Vũ khí #3: Covering Index (`INCLUDE`) & `Index Only Scan`

### 🎈 Hiểu bình dân
Quay lại ví dụ cuốn sách 10.000 trang. Khi bạn dùng `Index Scan` bình thường để tìm *"Đơn hàng của khách `user_1` có tổng tiền là bao nhiêu?"*:
- **Bước 1:** Tra mục lục theo `user_id` → biết đơn nằm ở Trang 4120, Trang 5012, Trang 8810...
- **Bước 2:** Lật từng trang sách đó lên để xem cột `total_amount` (tốn thêm nhiều lượt đọc Heap Page!).

Bây giờ, bạn chơi chiêu **Covering Index**: lúc in mục lục, bạn **ghi kèm luôn** cột `total_amount` ngay bên cạnh `user_id` ở dòng mục lục! Khi khách hỏi, bạn mở mục lục ra thấy ngay đáp án → **KHÔNG CẦN LẬT SÁCH GỐC NỮA!** Đó gọi là **`Index Only Scan`** (chỉ đọc mục lục).

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- **Cách 1 — Các cột nằm sẵn trong khóa Composite Index:** Nếu Index là `(showtime_id, seat_code)` mà bạn chỉ `SELECT seat_code WHERE showtime_id = 10` → toàn bộ cột cần dùng đều đã nằm sẵn trên Leaf Page!
- **Cách 2 — Dùng mệnh đề `INCLUDE` (từ PostgreSQL 11+):**
  ```sql
  CREATE INDEX idx_booking_user_cover
      ON booking (user_id, created_at DESC)
      INCLUDE (total_amount, status);
  ```
  **Khác nhau gì giữa `(user_id, created_at DESC, total_amount)` và `(user_id, created_at DESC) INCLUDE (total_amount)`?**
  - Cột trong `INCLUDE` **chỉ được lưu ở tầng Leaf (Lá)**, KHÔNG lưu ở tầng Root/Branch và KHÔNG tham gia sắp xếp!
  - Lợi ích: Tầng Root/Branch giữ được kích thước siêu nhỏ (cây thấp hơn, tốn ít RAM hơn), thậm chí bạn có thể `INCLUDE` cột mà B-Tree không so sánh được hoặc kèm theo `UNIQUE (col_a) INCLUDE (col_b)` mà không làm thay đổi ràng buộc duy nhất của `col_a`!
- **Chi tiết sâu 2 năm KN — Tờ giấy chứng nhận `Visibility Map`:** Vì PostgreSQL chạy cơ chế MVCC (đa phiên bản dữ liệu, sẽ học kỹ ở Ngày 10), Leaf Page của Index không lưu thông tin "dòng này đã commit hay bị xóa chưa". Để tránh phải nhảy sang Heap kiểm tra, PostgreSQL duy trì một bản đồ siêu nhỏ tên **Visibility Map (VM)** đánh dấu *"Heap Page số 4120 đã toàn dữ liệu sạch (all-visible) nhờ `VACUUM` chạy qua rồi"*. Nếu Page đó đã được đánh dấu sạch trong VM → `Index Only Scan` đạt `Heap Fetches: 0` (tốc độ tối đa!).

### 💻 Nhìn thẳng vào code dự án `cinema-booking`
Mở `SoldSeatRepository.java` (dòng 12–13):
```java
@Query("SELECT s.seatCode FROM SoldSeat s WHERE s.showtimeId = :showtimeId")
List<String> findSeatCodesByShowtimeId(@Param("showtimeId") Long showtimeId);
```
Và nhìn `booking-service/V1__init.sql` (dòng 45):
```sql
CONSTRAINT uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)
```
Tuyệt vời! Câu query chỉ cần `seat_code` với điều kiện `showtime_id = :showtimeId` — cả hai cột đều nằm gọn trong `uq_sold_seat_showtime_code`! PostgreSQL có thể quét `Index Only Scan` lấy danh sách ghế đã bán của suất chiếu trong nháy mắt mà **không cần đụng vào bảng `sold_seat` Heap**!

---

## 4.4 Vũ khí #4: Expression / Functional Index (Index theo biểu thức)

### 🎈 Hiểu bình dân
Sách mục lục thể loại phim được in chuẩn theo chữ có viết hoa: `Action`, `Comedy`, `Drama`.
Nhưng trên web, người dùng gõ `"action"`, `"ACTION"`, `"AcTiOn"`, nên lập trình viên cẩn thận viết: *"Cứ chuyển hết chữ trong sách sang chữ thường (`LOWER(genre)`) rồi so sánh với `'action'`"*.
Thế là mục lục bị... **vứt xó!** Vì trong mục lục xếp theo mã ký tự ASCII (`'A'` đứng trước `'a'`, khác hoàn toàn nhau), PostgreSQL không thể chắc chắn `'Action'` hay `'ACTION'` nằm ở đâu khi bạn áp hàm `LOWER()` vào cột!
Cách giải quyết cực đơn giản: **In riêng một mục lục lưu sẵn kết quả đã chạy hàm `LOWER(genre)`!**

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- PostgreSQL cho phép tạo Index không chỉ trên cột thô mà trên **kết quả của một biểu thức / hàm bất biến (`IMMUTABLE`)**:
  ```sql
  CREATE INDEX idx_movie_genre_lower ON movie_genre (LOWER(genre));
  ```
- Lúc `INSERT`/`UPDATE`, PostgreSQL tự tính sẵn `LOWER(genre)` rồi cất vào cây B-Tree.
- Lúc `SELECT`, miễn câu query viết đúng biểu thức `WHERE LOWER(genre) = 'action'`, Query Planner khớp ngay với Expression Index và chạy `Index Scan`!

### 💻 Nhìn thẳng vào code dự án `cinema-booking` (Bắt đúng 1 bug hiệu năng thật trong repo!)
Mở `movie-service/src/main/resources/db/migration/V1__init.sql` (dòng 32):
```sql
CREATE INDEX idx_movie_genre_genre ON movie_genre (genre);
```
Bây giờ mở `MovieRepository.java` (dòng 41):
```java
predicates.add(cb.equal(cb.lower(genreJoin), genre.trim().toLowerCase()));
```
Hibernate sinh ra câu SQL thật là:
```sql
SELECT DISTINCT m.* FROM movie m
JOIN movie_genre mg ON mg.movie_id = m.id
WHERE LOWER(mg.genre) = 'action';
```
💥 **BÙM!** Vì `LOWER(mg.genre)` bọc quanh cột `genre`, Index `idx_movie_genre_genre ON movie_genre (genre)` hoàn toàn **BỊ BỎ QUA**!
✅ **Cách chữa triệt để:** Thay (hoặc thêm) Expression Index:
```sql
CREATE INDEX idx_movie_genre_lower ON movie_genre (LOWER(genre));
```
*(Hoặc chuẩn hóa lưu `genre` viết thường ngay từ lúc tạo phim và so sánh trực tiếp `mg.genre = 'action'` — cách này còn sạch hơn nữa!)*

---

# CHƯƠNG 5: Ngoài B-Tree còn loại Index nào? (Biết để không ngỡ ngàng khi phỏng vấn)

B-Tree rất mạnh, nhưng nó chỉ giỏi khi mỗi dòng có **1 giá trị đơn** có thể xếp lớn-bé (`<`, `=`, `>`). Vậy nếu 1 dòng chứa **cả một đoạn văn**, **1 object JSON**, **1 mảng**, hay **bảng log khổng lồ 1 tỷ dòng** thì sao? PostgreSQL có 3 loại Index đặc chủng cực kỳ hay bị hỏi phỏng vấn:

## 5.1 GIN Index (Generalized Inverted Index — Chỉ mục đảo ngược)

- 🎈 **Hiểu bình dân:** Hãy lật ra **phần Tra cứu từ khóa (Index) ở cuối một cuốn sách giáo khoa dày**. Bạn thấy:
  - `Kafka` → Trang 12, 45, 88
  - `Postgres` → Trang 5, 12, 99
  Thay vì đánh mục lục cho *cả tiêu đề trang*, người ta **băm nhỏ nội dung thành từng mảnh (từ khóa / phần tử mảng / cặp key-value JSON)** rồi lập danh sách các dòng chứa mảnh đó!
- ⚙️ **Bên trong PostgreSQL:**
  - Dùng cực tốt cho: **`JSONB`** (`payload @> '{"type": "VIP"}'`), **Array** (`tags @> ARRAY['IMAX']`), **Full-Text Search** (`tsvector`), và tìm kiếm mờ có `%` ở đầu (`LIKE '%mai%'`, `ILIKE '%mai%'`) thông qua extension **`pg_trgm`** (cắt chuỗi `'mai'` thành các mảnh 3 ký tự — trigram: `'  m'`, `' ma'`, `'mai'`, `'ai '`).
  - **Đánh đổi:** GIN tốn dung lượng hơn và **cập nhật chậm hơn B-Tree** (vì 1 dòng văn bản có 50 từ phải chèn tới 50 mục vào Index — PostgreSQL giảm nhẹ bằng kỹ thuật `fastupdate` / pending list gom ghi theo lô).
- 💻 **Liên hệ `cinema-booking`:** Mở `MovieRepository.java` (dòng 23–27), phương thức `searchByKeyword` viết `WHERE LOWER(m.title) LIKE LOWER(CONCAT('%', :q, '%'))`. B-Tree bó tay hoàn toàn với `%` ở đầu! Nếu tìm trực tiếp trên Postgres (không dùng Elasticsearch), giải pháp chuẩn Production là bật `CREATE EXTENSION pg_trgm;` và đánh GIN Index:
  ```sql
  CREATE INDEX idx_movie_title_trgm ON movie USING GIN (LOWER(title) gin_trgm_ops);
  ```

## 5.2 Hash Index (Chỉ mục băm)

- 🎈 **Hiểu bình dân:** Giống **kệ gửi đồ ở siêu thị có công thức bí mật**: bạn đưa mã vé `TK-9981`, máy tính bấm 1 phép toán băm ra đúng số ngăn tủ `42` → mở thẳng tủ `42` trong 1 bước (`O(1)`). Nhưng nếu bạn hỏi *"Tìm cho tôi các tủ có mã từ `TK-1000` đến `TK-2000`"* → nhân viên lắc đầu chịu thua vì đồ bị rải ngẫu nhiên vào các tủ!
- ⚙️ **Bên trong PostgreSQL:**
  - **CHỈ hỗ trợ đúng 1 phép toán duy nhất là dấu bằng `=`**! Không hỗ trợ `<`, `>`, `BETWEEN`, `ORDER BY`, và không tạo được `UNIQUE` constraint.
  - Từ PostgreSQL 10 trở đi, Hash Index đã an toàn với `WAL` (crash-safe). Hữu ích khi cột khóa rất dài (ví dụ URL 500 ký tự, token dài) mà bạn chỉ bao giờ so sánh `=` — vì Hash chỉ lưu mã băm 4 bytes nên Index nhỏ gọn hơn B-Tree nhiều. Tuy nhiên 99% trường hợp thực tế người ta vẫn chọn B-Tree vì đa năng hơn.
- 💻 **Liên hệ `cinema-booking`:** Cột `webhook_event.transaction_ref` hoặc `payment.transaction_ref` nếu không cần `UNIQUE`/`PK` và chỉ lookup bằng `=`, về lý thuyết có thể dùng Hash, nhưng vì cần đảm bảo duy nhất (`PRIMARY KEY` / `UNIQUE`) nên `payment-service/V1__init.sql` dùng B-Tree là hoàn toàn hợp lý!

## 5.3 BRIN Index (Block Range Index — Gã tí hon xử lý bảng 1 tỷ dòng!)

- 🎈 **Hiểu bình dân:** Giả sử rạp phim có **1 tỷ tờ hóa đơn** được đóng sẵn vào các **thùng carton theo đúng thứ tự ngày tháng** (cứ 128 tờ xếp vào 1 thùng). Thay vì lập mục lục cho từng tờ hóa đơn (nặng cả chục GB!), bạn chỉ dán **1 cái nhãn nhỏ ngoài mỗi thùng**:
  - *Thùng 1: Từ `01/01/2026` đến `01/01/2026 04:00`*
  - *Thùng 2: Từ `01/01/2026 04:00` đến `01/01/2026 08:30`*
  Khi cần tìm hóa đơn lúc `06:00`, bạn liếc nhãn là bỏ qua sạch 999.999 thùng kia, chỉ khui đúng Thùng 2 ra đọc!
- ⚙️ **Bên trong PostgreSQL:**
  - BRIN lưu giá trị **`MIN` và `MAX`** cho mỗi nhóm liên tiếp `pages_per_range` (mặc định **128 Heap Pages = 1 MB dữ liệu**).
  - **Kích thước siêu nhỏ:** Một bảng log 100 GB đánh B-Tree lên `created_at` có thể tốn **5 – 10 GB**, còn đánh BRIN chỉ tốn... **vài trăm KB**!
  - **Điều kiện sống còn:** Dữ liệu vật lý trên đĩa **PHẢI có độ tương quan cao với giá trị cột** (tức là bảng chỉ thêm mới `append-only` theo thời gian `created_at` và hiếm khi sửa/xáo trộn vị trí). Nếu dữ liệu bị xáo trộn lung tung (như `user_id` hay `UUID v4`), `MIN` và `MAX` của mọi thùng đều trùm lên nhau → BRIN hoàn toàn vô dụng!
- 💻 **Liên hệ `cinema-booking`:** Nếu sau này bảng `outbox_event` hoặc `processed_event` giữ lịch sử 1 năm (hàng trăm triệu dòng chỉ `INSERT` tăng dần theo `created_at` / `processed_at`) để audit, đánh `CREATE INDEX idx_processed_at_brin ON processed_event USING BRIN (processed_at);` sẽ giúp tra cứu theo khoảng ngày nhanh gấp trăm lần mà gần như không tốn dung lượng đĩa!

### Bảng tóm tắt chọn nhanh loại Index (Cứu cánh khi phỏng vấn)

| Loại Index | Giỏi nhất việc gì? | Hỗ trợ toán tử | Điểm yếu / Lưu ý |
| :--- | :--- | :--- | :--- |
| **B-Tree** *(mặc định)* | 95% query thường, PK, Unique, sắp xếp | `=`, `<`, `>`, `BETWEEN`, `IN`, `LIKE 'abc%'`, `ORDER BY` | Không tìm được `LIKE '%abc%'`, nặng với bảng log tỷ dòng |
| **GIN** | `JSONB`, Array, Full-Text, `pg_trgm` (`%abc%`) | `@>`, `?`, `@@`, `LIKE '%abc%'` (với `pg_trgm`) | Ghi/cập nhật chậm hơn B-Tree, dung lượng lớn hơn |
| **Hash** | So khớp chính xác chuỗi/token rất dài | **Chỉ `=`** | Không sort, không range, không làm `UNIQUE`/`PK` |
| **BRIN** | Bảng log / time-series `append-only` cực lớn | `<`, `>`, `BETWEEN`, `=` theo cụm Page | Vô dụng nếu dữ liệu không xếp theo thứ tự vật lý trên đĩa |

---

# CHƯƠNG 6: 7 Lý Do Khiến Index Có Sẵn Mà PostgreSQL "Bơ" Không Dùng

Đây là phần "ăn tiền" nhất cả trong đi làm lẫn phỏng vấn! Rất nhiều dev mới than trời: *"Em tạo Index rồi mà sao query vẫn `Seq Scan` chậm rì vậy anh?!"*.

Trước khi vào 7 lý do, hãy hiểu nhanh 2 từ khóa phỏng vấn cực hay gặp:
- 🎈 **Cardinality (Độ đa dạng giá trị):** Trong 10.000 suất chiếu, cột `hot` (`BOOLEAN`) chỉ có đúng **2 giá trị** (`true` / `false`) → Cardinality cực thấp. Ngược lại, cột `ticket_code` có **10.000 giá trị khác nhau** → Cardinality cực cao!
- 🎈 **Selectivity (Độ chọn lọc):** Là tỷ lệ số dòng bạn lọc ra so với cả bảng. Lọc ra 1 dòng trong 10.000 dòng (0.01%) → độ chọn lọc cao (tuyệt vời cho Index!). Lọc ra 9.500 dòng trong 10.000 dòng (95%, ví dụ `WHERE hot = false`) → độ chọn lọc cực thấp (tra mục lục 9.500 lần rồi lật đi lật lại cả cuốn sách còn chậm hơn đọc thẳng từ trang 1 đến hết!).

Dưới đây là **7 lý do kinh điển** kèm ví dụ thực tế:

### Lý do 1: Bọc hàm hoặc phép toán quanh cột đã đánh Index
Khi cột bị biến đổi bằng hàm (`LOWER()`, `DATE()`, `+ 1`...), PostgreSQL không thể đối chiếu trực tiếp với giá trị gốc trong cây B-Tree.
- ❌ **SAI:** `WHERE LOWER(genre) = 'action'` *(khi chỉ có `idx_movie_genre_genre ON movie_genre (genre)`)*
- ❌ **SAI:** `WHERE start_time + INTERVAL '1 hour' > now()`
- ✅ **ĐÚNG:** Tạo Expression Index `ON movie_genre (LOWER(genre))`, hoặc chuyển phép toán sang vế bên phải: `WHERE start_time > now() - INTERVAL '1 hour'`!

### Lý do 2: Dùng `LIKE` có ký tự đại diện `%` ở đầu chuỗi
B-Tree xếp chuỗi theo bảng chữ cái từ trái sang phải. Biết chữ cái đầu (`'Mai%'`) thì tra được; không biết chữ cái đầu (`'%mai%'`) thì giống như tìm người trong danh bạ mà chỉ nhớ *3 chữ cuối của tên*.
- ❌ **SAI:** `WHERE title LIKE '%Mai%'` *(B-Tree chịu thua)*
- ✅ **ĐÚNG:** `WHERE title LIKE 'Mai%'` *(B-Tree dùng được với `varchar_pattern_ops` hoặc locale `C`)*, hoặc dùng **GIN + `pg_trgm`** (hoặc Elasticsearch như `MovieSearchRepository` trong repo!).

### Lý do 3: Vi phạm quy tắc `Leftmost Prefix` trên Composite Index
- ❌ **SAI:** Chỉ có `idx_showtime_movie_start (movie_id, start_time)` nhưng lại query `WHERE start_time >= '2026-12-22'` (bỏ quên `movie_id`).
- ✅ **ĐÚNG:** Tạo thêm `idx_showtime_start_time (start_time)` (như `cinema-service/V1__init.sql` đã làm) hoặc luôn lọc kèm cột trái nhất `movie_id`.

### Lý do 4: Ép kiểu ngầm hoặc sai kiểu dữ liệu (`'123'` vs `123`) — Lỗi "chết lặng" cực hay gặp!
Khi kiểu dữ liệu của cột trong DB không khớp kiểu giá trị bạn truyền từ Java/SQL, Database buộc phải ép kiểu cột ở vế trái (`CAST(col AS ...)`), làm hỏng hoàn toàn cây B-Tree (y hệt bọc hàm quanh cột!):
- ❌ **SAI:**
  - Cột `user_id` kiểu `VARCHAR(100)` (như bảng `booking` & `payment`), bạn lại ép kiểu `WHERE user_id::BIGINT = 123` (hoặc trên MySQL viết `WHERE user_id = 123` sẽ tự ép ngầm cả cột về số → mất Index ngay; còn PostgreSQL báo lỗi `operator does not exist` để cảnh báo bạn!).
  - Cột `movie_id` kiểu `BIGINT` hoặc `release_date` kiểu `DATE`, bạn lại so với kiểu rộng hơn gây ép kiểu ngầm ở vế trái (ví dụ `WHERE release_date::TIMESTAMPTZ >= ...` hay `WHERE id = 123.0` kiểu `NUMERIC` trên một số truy vấn).
- ✅ **ĐÚNG:** Luôn truyền **đúng y hệt kiểu dữ liệu của cột** (`WHERE user_id = '123'`, `WHERE movie_id = 123`). Nếu bắt buộc phải ép kiểu, hãy ép ở **vế phải** (giá trị truyền vào), tuyệt đối không đụng vào tên cột ở vế trái!

### Lý do 5: Độ chọn lọc quá thấp (Low Selectivity / Low Cardinality)
Nhìn cột `hot BOOLEAN NOT NULL DEFAULT FALSE` trên bảng `showtime`, hay `status` trên bảng `payment` (95% giao dịch ở trạng thái `'SUCCEEDED'`):
- ❌ **SAI:** Đánh B-Tree thường lên `hot` rồi query `WHERE hot = false` (trả về 95% bảng!). Query Planner tính chi phí thấy nhảy cóc Index đọc 95% Heap Page còn đắt gấp nhiều lần `Seq Scan` một mạch → nó chủ động **"bơ"** Index!
- ✅ **ĐÚNG:** Nếu chỉ hay tìm các suất chiếu **nổi bật (5% ít ỏi)**, hãy dùng **Partial Index**: `CREATE INDEX idx_showtime_hot ON showtime (start_time) WHERE hot = true;`!

### Lý do 6: Bảng quá nhỏ (vài chục đến vài trăm dòng)
Khi bạn test trên máy local bảng `cinema` chỉ có **5 rạp** (nằm gọn trong đúng **1 Page 8 KB**!):
- ❌ **Hiểu lầm:** Chạy `EXPLAIN` thấy `Seq Scan on cinema` rồi hoảng hốt tưởng Index bị hỏng!
- ✅ **Sự thật:** Đọc 1 Page Heap mất đúng **1 lần đọc**; còn dùng Index phải đọc **1 Page Index + 1 Page Heap = 2 lần đọc**! Query Planner quá thông minh nên nó chọn `Seq Scan` cho nhanh. Đừng đánh giá hiệu năng Index trên bảng có 10 dòng dữ liệu test!

### Lý do 7: Dùng `OR` trên 2 cột khác nhau
- ❌ **SAI:** `WHERE movie_id = 5 OR hall_id = 2` (nếu 1 trong 2 cột không có Index, hoặc cả hai ghép lại phức tạp → Planner dễ rơi về `Seq Scan` toàn bảng; nếu cả 2 cột đều có Index, Postgres có thể dùng `BitmapOr` nhưng vẫn chậm hơn nhiều so với 1 Index chuẩn). Ví dụ rõ nhất là `MovieRepository.searchByKeyword` với 5 mệnh đề `OR` nối liền nhau!
- ✅ **ĐÚNG:** Khi cần gộp kết quả từ 2 cột khác nhau đều có Index, cân nhắc tách bằng `UNION` / `UNION ALL` (nếu không trùng), hoặc dùng Full-Text Search / Elasticsearch cho tìm kiếm đa trường.

---

# CHƯƠNG 7: Bảo trì Index trên Production (Người mới cũng hiểu được vận hành thật)

Tạo Index trên máy local mất 5 mili-giây. Nhưng đụng vào Index trên Production đang có **5.000 khách tranh nhau đặt vé phim bom tấn** mà làm ẩu thì... sập cả rạp! Có 3 bài học xương máu bạn bắt buộc phải nắm:

## 7.1 Phát hiện & Dọn dẹp Index dư thừa (Redundant Index)

### 🎈 Hiểu bình dân
Giả sử bạn đã có sẵn cuốn danh bạ xếp theo `(Họ, Tên)` rồi, nhưng lại đi in thêm một cuốn danh bạ thứ 2 chỉ ghi `(Họ)`. Cuốn thứ 2 gần như **vô tác dụng** vì mọi thứ nó làm được cuốn thứ 1 đều làm được — trong khi mỗi lần có người mới, bạn phải mất công chép tay vào **cả 2 cuốn**!

### 💻 Soi thẳng vào 4 file `V1__init.sql` của `cinema-booking`!
Hãy kiểm tra lại các bảng trong repo — bạn sẽ bất ngờ khi phát hiện **4 cặp Index dư thừa thật 100%** (lỗi rất phổ biến ở các dự án thực tế khi dev tự thêm Index cho mọi Foreign Key mà quên rằng `UNIQUE` đã cover sẵn cột trái nhất!):

| File `V1__init.sql` | Index đã có từ `UNIQUE` (Trùm trái nhất) | Index bị dư thừa (Có thể bỏ!) |
| :--- | :--- | :--- |
| `booking-service` (`sold_seat`) | `uq_sold_seat_showtime_code (showtime_id, seat_code)` | **`idx_sold_seat_showtime (showtime_id)`** |
| `booking-service` (`booking_seat`) | `uq_booking_seat_booking_code (booking_id, seat_code)` | **`idx_booking_seat_booking_id (booking_id)`** |
| `cinema-service` (`hall`) | `uq_hall_cinema_name (cinema_id, name)` | **`idx_hall_cinema_id (cinema_id)`** |
| `cinema-service` (`seat`) | `uq_seat_hall_code (hall_id, code)` | **`idx_seat_hall_id (hall_id)`** |

Đặc biệt ở bảng `sold_seat`: `uq_sold_seat_showtime_code (showtime_id, seat_code)` không chỉ thay thế hoàn toàn `idx_sold_seat_showtime (showtime_id)` theo quy tắc `Leftmost Prefix`, mà còn giúp query `SELECT seat_code FROM sold_seat WHERE showtime_id = ?` chạy được **`Index Only Scan`**! Giữ lại `idx_sold_seat_showtime` chỉ làm tốn thêm ổ đĩa và làm chậm mỗi lệnh `INSERT` lúc khách chốt mua vé.

> 🛠️ **Lệnh kiểm tra Index "ngồi chơi xơi nước" trên Production:**
> ```sql
> SELECT relname AS table_name, indexrelname AS index_name,
>        idx_scan AS times_used, pg_size_pretty(pg_relation_size(indexrelid)) AS size
> FROM pg_stat_user_indexes
> WHERE idx_scan = 0 AND indexrelname NOT LIKE '%_pkey'
> ORDER BY pg_relation_size(indexrelid) DESC;
> ```

## 7.2 Index Bloat (Index bị "phình rỗng" / phồng hơi)

### 🎈 Hiểu bình dân
Tưởng tượng quyển sổ mục lục ban đầu ghi 1.000 dòng trong 10 trang. Suốt 1 năm, bạn liên tục **gạch bỏ** các dòng cũ và viết dòng mới vào cuối sổ. Giờ tuy chỉ còn 200 dòng còn hiệu lực, nhưng quyển sổ đã dày tới **50 trang**, trong đó 80% diện tích là... khoảng trắng và chữ bị gạch! Bạn vẫn phải lật qua 50 trang trống rỗng đó để tìm 200 dòng. Hiện tượng sổ phình to nhưng ruột rỗng gọi là **Index Bloat**.

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- Do cơ chế MVCC, lệnh `DELETE` và `UPDATE` không xóa vật lý ngay dữ liệu cũ mà đánh dấu là "dòng chết" (*dead tuples*).
- `autovacuum` dọn dẹp chỗ trống để tái sử dụng cho lần ghi sau, nhưng nó **hiếm khi thu nhỏ kích thước file Index trả lại cho ổ đĩa** — đặc biệt với các bảng bị `UPDATE`/`DELETE` liên tục (như `outbox_event` hay `booking.status`).
- **Cách xử lý trên Production:**
  - Chạy **`REINDEX INDEX CONCURRENTLY idx_name;`** (có từ PostgreSQL 12+) để dựng lại một cây B-Tree mới nén chặt, tinh gọn rồi tráo sang mà không khóa ứng dụng!
  - Lưu ý nhẹ: PostgreSQL 13+ đã có thêm tính năng **B-Tree Deduplication** giúp tự động nén các khóa trùng lặp (như nhiều booking cùng 1 `user_id`), giảm Bloat đáng kể.

## 7.3 Luật thép Production: Luôn dùng `CREATE INDEX CONCURRENTLY`!

### 🎈 Hiểu bình dân (Ví dụ sửa đường!)
Giả sử đại lộ chính dẫn vào rạp chiếu phim (bảng `booking` đang có 20 triệu dòng) cần sơn thêm vạch kẻ đường mới (thêm 1 Index mới):
- **Cách thường (`CREATE INDEX ...`):** Đội thi công **dựng rào chắn đóng cứng cả đại lộ** để sơn cho nhanh (mất 3 phút). Toàn bộ xe khách đến đặt vé (`INSERT`), thanh toán (`UPDATE`), hủy vé (`DELETE`) đều **kẹt cứng đứng chờ 3 phút** → API timeout hàng loạt, HikariCP cạn sạch connection, sập hệ thống!
- **Cách Production (`CREATE INDEX CONCURRENTLY ...`):** Đội thi công **sửa từng làn đường một**, xe vẫn đi lại bình thường không ai bị chặn! Đổi lại, thời gian thi công chậm hơn (mất 6–8 phút vì phải quét bảng 2 lượt), nhưng **khách hàng không hề hay biết** (zero downtime)!

### ⚙️ Bên trong PostgreSQL thực sự chạy thế nào
- `CREATE INDEX` thường giữ khóa **`SHARE` lock** trên bảng: cho phép `SELECT`, nhưng **CHẶN SẠCH mọi `INSERT`, `UPDATE`, `DELETE`** trong suốt thời gian xây Index!
- `CREATE INDEX CONCURRENTLY` chỉ giữ khóa **`SHARE UPDATE EXCLUSIVE` lock**: **KHÔNG chặn `SELECT`, `INSERT`, `UPDATE`, `DELETE`**!
- **2 cái bẫy kinh điển của `CONCURRENTLY` mà dân 2 năm KN PHẢI biết:**
  1. **KHÔNG thể chạy bên trong một Transaction (`BEGIN ... COMMIT`)!** Với **Flyway** trong Spring Boot, mặc định mỗi file migration được bọc trong 1 transaction. Nếu bạn viết `CREATE INDEX CONCURRENTLY` vào `V2__add_idx.sql`, Flyway sẽ báo lỗi ngay lập tức trừ khi bạn cấu hình non-transactional migration (Flyway >= 9 tự phát hiện hoặc tạo file `V2__add_idx.sql.conf` với `executeInTransaction=false`).
  2. **Có thể để lại `INVALID` Index nếu thất bại giữa chừng** (ví dụ đang xây Unique Index thì đụng dữ liệu trùng). Index `INVALID` không được dùng cho query nhưng vẫn tốn công cập nhật khi ghi! Luôn kiểm tra `pg_index.indisvalid = false` và xóa bằng `DROP INDEX CONCURRENTLY` nếu fail.

---

# CHƯƠNG 8: Thực Hành "Kiến Trúc Sư DB" & 10 Câu Hỏi Phỏng Vấn Chuẩn 30 Giây

## 🏗️ Phần A — 4 Bài tập "Bạn là Kiến trúc sư DB — Chọn Index nào?"

Hãy thử tự suy nghĩ và viết câu lệnh `CREATE INDEX` trước khi bấm mở đáp án nhé!

### Bài tập 1: Trang "Lịch sử thanh toán gần đây của tôi" (`payment-service`)
Hệ thống thêm tính năng xem lịch sử thanh toán của khách, lọc theo trạng thái và sắp xếp mới nhất lên đầu:
```sql
SELECT id, booking_id, amount, status, created_at
FROM payment
WHERE user_id = 'user-42'
  AND status = 'SUCCEEDED'
ORDER BY created_at DESC
LIMIT 20;
```
Hiện tại `payment-service/V1__init.sql` chỉ có 2 Index rời: `idx_payment_user_id (user_id)` và `idx_payment_status (status)`. Bạn thiết kế Index mới thế nào?

<details>
<summary>👉 Bấm để xem đáp án & giải thích chi tiết</summary>

**Đáp án tối ưu:**
```sql
CREATE INDEX CONCURRENTLY idx_payment_user_status_created
    ON payment (user_id, status, created_at DESC);
```
*(Thậm chí nếu muốn `Index Only Scan` siêu nhanh có thể thêm `INCLUDE (id, booking_id, amount)` nếu bảng cực lớn!)*

**Giải thích:**
1. **Equality (`=`) đứng trước:** `user_id` và `status` đều so sánh bằng `=`. Đặt `user_id` lên **đầu tiên** vì: (a) độ đa dạng (Cardinality) của `user_id` cao hơn `status` rất nhiều, và (b) nhờ `Leftmost Prefix`, Index mới này **thay thế luôn `idx_payment_user_id (user_id)`** (có thể xóa `idx_payment_user_id` cho đỡ thừa!).
2. **`ORDER BY` đứng sau cùng:** Đặt `created_at DESC` cuối cùng giúp PostgreSQL lấy thẳng 20 dòng đầu trên tầng Leaf mà **không phải Sort**!
3. Nhớ dùng `CONCURRENTLY` vì bảng `payment` đang có khách thanh toán liên tục.

</details>

### Bài tập 2: Tìm suất chiếu HOT sắp diễn ra trên trang chủ (`cinema-service`)
Trang chủ chạy mỗi giây một query lấy 10 suất chiếu **HOT** sắp mở bán (chỉ có khoảng 2% tổng số suất chiếu có `hot = true`, còn lại 98% là `hot = false`):
```sql
SELECT id, movie_title, hall_id, start_time, base_price
FROM showtime
WHERE hot = true
  AND start_time >= now()
ORDER BY start_time ASC
LIMIT 10;
```
Nên tạo Index gì để vừa nhanh như chớp vừa siêu nhẹ?

<details>
<summary>👉 Bấm để xem đáp án & giải thích chi tiết</summary>

**Đáp án tối ưu (Partial Index!):**
```sql
CREATE INDEX CONCURRENTLY idx_showtime_hot_start
    ON showtime (start_time ASC)
    WHERE hot = true;
```

**Giải thích:**
- Cột `hot` chỉ có 2 giá trị (`true`/`false`), và ta **chỉ quan tâm 2% dòng `hot = true`**.
- Dùng **Partial Index** giúp giảm kích thước Index đi **50 lần** (bỏ sạch 98% dòng `hot = false`)!
- Cột khóa là `start_time ASC` vừa thỏa điều kiện Range `start_time >= now()` vừa khớp luôn `ORDER BY start_time ASC LIMIT 10` — đọc vài dòng đầu là dừng ngay!

</details>

### Bài tập 3: Tìm kiếm phim theo tên diễn viên không phân biệt hoa/thường (`movie-service`)
Nhìn bảng `movie_cast` trong `movie-service/V1__init.sql`:
```sql
CREATE TABLE movie_cast (
    movie_id   BIGINT NOT NULL REFERENCES movie(id) ON DELETE CASCADE,
    cast_order INTEGER NOT NULL,
    actor_name VARCHAR(150) NOT NULL,
    PRIMARY KEY (movie_id, cast_order)
);
```
PM yêu cầu 2 tính năng:
- **(a)** Click vào tên diễn viên cố định để xem mọi phim của họ: `WHERE LOWER(actor_name) = 'trấn thành'`
- **(b)** Ô search gõ dở giữa tên: `WHERE actor_name ILIKE '%thành%'`

Mỗi yêu cầu (a) và (b) cần loại Index nào?

<details>
<summary>👉 Bấm để xem đáp án & giải thích chi tiết</summary>

- **Cho yêu cầu (a) — Khớp chính xác không phân biệt hoa/thường:** Dùng **Expression B-Tree Index**:
  ```sql
  CREATE INDEX CONCURRENTLY idx_movie_cast_actor_lower
      ON movie_cast (LOWER(actor_name));
  ```
- **Cho yêu cầu (b) — Tìm chuỗi con có `%` ở đầu (`ILIKE '%thành%'`):** B-Tree hoàn toàn bó tay! Cần bật extension `pg_trgm` và dùng **GIN Index**:
  ```sql
  CREATE EXTENSION IF NOT EXISTS pg_trgm;
  CREATE INDEX CONCURRENTLY idx_movie_cast_actor_trgm
      ON movie_cast USING GIN (actor_name gin_trgm_ops);
  ```
  *(Thú vị: GIN + `gin_trgm_ops` hỗ trợ cả `ILIKE '%thành%'` lẫn `=` hoặc `LOWER(actor_name) = ...` nếu query viết lại bằng `ILIKE`, nên nếu chỉ muốn quản lý 1 Index duy nhất cho cả 2 thì GIN trigram gánh được cả hai!)*

</details>

### Bài tập 4: Báo cáo tổng doanh thu theo `showtime_id` không cần chạm vào bảng gốc (`booking-service`)
Dashboard rạp phim thường xuyên chạy thống kê doanh thu vé đã xác nhận cho từng suất chiếu:
```sql
SELECT showtime_id, SUM(total_amount)
FROM booking
WHERE showtime_id = 108
  AND status = 'CONFIRMED'
GROUP BY showtime_id;
```
Hiện có `idx_booking_showtime ON booking (showtime_id)`, nhưng 1 suất chiếu IMAX có 400 vé → phải nhảy vào Heap 400 lần để đọc `status` và `total_amount`. Thiết kế Index để biến nó thành **`Index Only Scan`**!

<details>
<summary>👉 Bấm để xem đáp án & giải thích chi tiết</summary>

**Đáp án tối ưu (Partial + Covering Index kết hợp!):**
```sql
CREATE INDEX CONCURRENTLY idx_booking_showtime_confirmed_revenue
    ON booking (showtime_id)
    INCLUDE (total_amount)
    WHERE status = 'CONFIRMED';
```
*(Hoặc nếu cần thống kê cho mọi status thì bỏ `WHERE` và viết `ON booking (showtime_id, status) INCLUDE (total_amount)`).*

**Giải thích:**
- `WHERE status = 'CONFIRMED'` lọc gọn chỉ các vé đã bán thành công.
- `INCLUDE (total_amount)` cất sẵn tiền vé ngay trên tầng Leaf → PostgreSQL tính `SUM(total_amount)` ngay từ Index mà **không cần nhảy vào 400 Heap Pages** (`Index Only Scan`)!

</details>

---

## 🎯 Phần B — 10 Câu Hỏi Phỏng Vấn Backend 2 Năm KN (Hiểu bản chất + Đáp án chuẩn 30 giây)

### Câu 1: B-Tree Index hoạt động thế nào và tại sao tìm trong hàng chục triệu dòng vẫn chỉ tốn vài mili-giây?
- **Hiểu cho chắc:** B-Tree trong PostgreSQL là cây cân bằng nhiều nhánh (B+Tree), mỗi nút là 1 Page 8 KB chứa tới ~300–400 con trỏ. Nhờ hệ số phân nhánh cực lớn, 27 triệu dòng chỉ cần cây cao 3 tầng (`O(log_B N)`), mọi đường đi từ Root xuống Leaf đều dài như nhau, nên chỉ tốn 3–4 lần đọc Page để tìm ra tọa độ `ctid`.
- **Đáp án 30 giây:** *"B-Tree trong Postgres tổ chức khóa đã sắp xếp theo cấu trúc cây cân bằng nhiều tầng, mỗi node là 1 Page 8 KB có fan-out vài trăm nhánh. Nhờ vậy độ phức tạp là `O(log N)` với cơ số rất lớn — bảng chục triệu dòng cây chỉ cao 3–4 tầng, chỉ tốn 3–4 lượt đọc Page để lấy `ctid` trỏ tới Heap, thay vì `Seq Scan` hàng trăm nghìn Page."*

### Câu 2: Tại sao không nên đánh Index lên tất cả các cột của bảng?
- **Hiểu cho chắc:** Đọc nhanh nhưng ghi chậm và tốn tài nguyên. Mỗi `INSERT`/`UPDATE`/`DELETE` phải sửa thêm toàn bộ các cây Index, dễ gây `Page Split`, phá vỡ tối ưu `HOT Update`, tốn đĩa và chiếm dụng RAM `shared_buffers`.
- **Đáp án 30 giây:** *"Index tăng tốc đọc nhưng đánh đổi bằng chi phí ghi và dung lượng. Mỗi lần `INSERT`/`UPDATE`/`DELETE`, Postgres phải cập nhật mọi Index bị ảnh hưởng, ghi thêm WAL, có nguy cơ gây Page Split và làm mất tối ưu HOT Update khi sửa cột có Index. Ngoài ra quá nhiều Index cũng làm phình ổ đĩa và đẩy dữ liệu nóng ra khỏi RAM cache."*

### Câu 3: Giải thích quy tắc `Leftmost Prefix` và quy tắc `Equality` trước `Range` trong Composite Index?
- **Hiểu cho chắc:** Composite Index `(a, b, c)` sắp theo `a` trước, bằng `a` mới sắp `b`, bằng `(a, b)` mới sắp `c`. Bỏ `a` thì `b` mất thứ tự. Còn khi `b` dùng Range (`>`, `<`), `c` mất thứ tự liên tục nên chỉ dùng được `a` và `b` để thu hẹp khoảng quét.
- **Đáp án 30 giây:** *"Composite Index `(a, b, c)` sắp xếp dữ liệu theo thứ tự từ điển từ trái sang phải. Vì thế query phải lọc từ cột trái nhất (`a`, hoặc `a, b`, hoặc `a, b, c`) mới tận dụng được B-Tree — gọi là Leftmost Prefix. Ngoài ra nên đặt các cột lọc dấu `=` lên trước cột Range (`>`, `<`, `BETWEEN`) hoặc `ORDER BY`, vì ngay sau cột Range đầu tiên, các cột phía sau không còn thứ tự liên tục để thu hẹp khoảng tìm kiếm nữa."*

### Câu 4: Foreign Key trong PostgreSQL có tự động tạo Index không? Hậu quả gì nếu quên?
- **Hiểu cho chắc:** Khác MySQL InnoDB, PostgreSQL chỉ tự tạo Index cho `PRIMARY KEY` và `UNIQUE`, **KHÔNG** tự tạo cho `FOREIGN KEY`.
- **Đáp án 30 giây:** *"Không — khác với MySQL InnoDB, PostgreSQL không tự tạo Index cho cột Foreign Key. Nếu quên đánh Index cho cột FK ở bảng con, không chỉ câu `JOIN` bị chậm mà mỗi lệnh `DELETE` ở bảng cha sẽ kích hoạt `Seq Scan` toàn bộ bảng con để kiểm tra ràng buộc `RESTRICT`/`CASCADE`, rất dễ gây nghẽn lock trên Production."*

### Câu 5: Partial Index là gì? Cho một ví dụ thực tế em từng dùng trong dự án?
- **Hiểu cho chắc:** Là Index có thêm `WHERE` chỉ lập chỉ mục một tập con nhỏ dữ liệu "nóng". Nhỏ gọn, nằm gọn trên RAM, giảm ghi.
- **Đáp án 30 giây:** *"Partial Index là Index có mệnh đề `WHERE` chỉ đánh lên tập con dữ liệu thỏa điều kiện. Trong dự án `cinema-booking` của em, bảng `outbox_event` dùng `CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL`, và `booking` dùng Partial Index `WHERE status = 'PENDING'` cho job hủy vé hết hạn. Nhờ đó 99% bản ghi lịch sử không bị đưa vào Index, giữ Index siêu nhỏ và nằm gọn trong RAM."*

### Câu 6: Phân biệt `Index Scan` và `Index Only Scan`? `INCLUDE` dùng để làm gì?
- **Hiểu cho chắc:** `Index Scan` tra mục lục lấy `ctid` rồi vẫn phải nhảy sang Heap lấy các cột khác. `Index Only Scan` đọc đủ cột ngay trên Leaf Page của Index (kết hợp `Visibility Map`) mà không cần vào Heap.
- **Đáp án 30 giây:** *"`Index Scan` tìm `ctid` từ Index rồi phải truy cập thêm Heap Page để lấy các cột trong `SELECT`. Còn `Index Only Scan` lấy đủ mọi cột ngay từ Leaf Page của Index (nhờ `Visibility Map` xác nhận trang đã all-visible) nên tránh được Random I/O vào Heap. Mệnh đề `INCLUDE` giúp đính kèm thêm các cột phụ vào tầng Leaf của Covering Index mà không làm phình các tầng Root/Branch."*

### Câu 7: Tại sao có sẵn Index rồi mà PostgreSQL vẫn chọn `Seq Scan`? Kể ít nhất 4 lý do!
- **Hiểu cho chắc:** Planner ước lượng dựa trên chi phí (Cost-Based) hoặc cú pháp làm mất khả năng tra cây.
- **Đáp án 30 giây:** *"Thường do 5 nhóm nguyên nhân chính: (1) Bọc hàm quanh cột như `LOWER(genre)` mà chưa có Expression Index; (2) Dùng `LIKE '%abc%'` có wildcard ở đầu với B-Tree; (3) Vi phạm Leftmost Prefix hoặc ép kiểu ngầm trên cột; (4) Độ chọn lọc quá thấp (như lọc `hot = false` chiếm 95% bảng) nên Planner tính `Seq Scan` rẻ hơn nhảy Random I/O; và (5) Bảng còn quá nhỏ chỉ vài Page."*

### Câu 8: Khi nào em chọn GIN hoặc BRIN thay vì B-Tree?
- **Hiểu cho chắc:** GIN cho dữ liệu đa giá trị/tìm chuỗi con (`JSONB`, Array, `pg_trgm`); BRIN cho bảng khổng lồ xếp theo thứ tự thời gian `append-only`.
- **Đáp án 30 giây:** *"Em dùng **GIN** khi 1 dòng chứa nhiều phần tử cần tra cứu như `JSONB`, mảng, Full-Text Search, hoặc tìm kiếm mờ `ILIKE '%keyword%'` kết hợp extension `pg_trgm`. Còn em chọn **BRIN** cho bảng log/audit hàng trăm triệu dòng chỉ `INSERT` tăng dần theo `created_at` — BRIN chỉ lưu min/max cho mỗi nhóm 128 Page nên nhẹ hơn B-Tree hàng nghìn lần."*

### Câu 9: Thêm Index mới lên bảng `booking` đang chạy Production có hàng triệu dòng cần làm thế nào?
- **Hiểu cho chắc:** `CREATE INDEX` thường sẽ lock ghi (`SHARE` lock) làm sập tính năng đặt vé. Phải dùng `CONCURRENTLY` và nhớ Flyway không được bọc transaction.
- **Đáp án 30 giây:** *"Bắt buộc phải dùng `CREATE INDEX CONCURRENTLY` vì `CREATE INDEX` thường giữ `SHARE` lock chặn toàn bộ `INSERT`/`UPDATE`/`DELETE` trên bảng. `CONCURRENTLY` chỉ dùng `SHARE UPDATE EXCLUSIVE` lock nên không gây downtime. Khi tích hợp Flyway cần tắt transaction cho file migration đó vì `CONCURRENTLY` không chạy được trong transaction block, và kiểm tra lại xem Index có bị trạng thái `INVALID` không sau khi chạy."*

### Câu 10: Index Bloat là gì và làm sao phát hiện, xử lý Index thừa / phình trên Production?
- **Hiểu cho chắc:** Do MVCC + `UPDATE`/`DELETE` liên tục, trang Index để lại nhiều khoảng trống không trả về đĩa, làm query chậm dần.
- **Đáp án 30 giây:** *"Index Bloat là tình trạng file Index phình to chứa nhiều vùng trống do MVCC dead tuples và Page Split sau thời gian dài `UPDATE`/`DELETE`. Em theo dõi Index thừa qua `pg_stat_user_indexes` (cột `idx_scan = 0`) và xóa bằng `DROP INDEX CONCURRENTLY`; còn với Index bị bloat nặng trên Postgres 12+, em chạy `REINDEX INDEX CONCURRENTLY` để dựng lại cây gọn gàng mà không khóa traffic đặt vé."*

---

> 🎉 **Chúc mừng bạn đã hoàn thành Ngày 8!** Bạn vừa đi từ con số 0 (*tờ giấy 8 KB & cuốn danh bạ điện thoại*) cho tới tận cốt lõi vận hành PostgreSQL Production.
> **Bước tiếp theo:** Hãy mở ngay **[NGÀY 9 — `EXPLAIN (ANALYZE, BUFFERS)` & Tối Ưu SQL Chậm](./DAY_09_DEEP_EXPLAIN_ANALYZE_SQL_TUNING.md)** để học cách tự tay "chụp X-quang" xem PostgreSQL thực sự đang dùng Index nào trong từng câu SQL của `cinema-booking`!
