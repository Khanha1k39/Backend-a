# NGÀY 14 — Sổ Tay Tổng Ôn & Mock Interview Toàn Chương Database (Master Review Tuần 2)

> **Phạm vi phủ sóng:** Toàn bộ **Ngày 2** + **Tuần 2 (Ngày 8, 9, 10, 11, 12, 13)** — từ Flyway & Schema, JPA/Hibernate & N+1/OSIV, `@Transactional`, REST/Validation/`PagedModel`, PostgreSQL Index & `EXPLAIN ANALYZE`, cho tới MVCC, Isolation Levels & Locking trên chính codebase `cinema-booking`.
>
> **Tinh thần sổ tay:** Giải thích dễ hiểu cho người **chưa có kinh nghiệm thực chiến**, nhưng câu trả lời sắc bén chuẩn ứng viên **Backend Java Spring Boot ~2 năm kinh nghiệm**.

---

## CHƯƠNG 1: Bản Đồ Tư Duy Tổng Hợp Toàn Chương Database (1 Trang Thông Suốt 7 Ngày)

Đừng học rời rạc từng bài! Mọi thứ bạn đọc suốt 7 ngày qua thực chất là **một đường ống duy nhất** chạy từ lúc người dùng bấm nút trên trình duyệt đến khi dữ liệu nằm yên trên đĩa cứng PostgreSQL:

```mermaid
flowchart TD
    A["1. Client Request (HTTP JSON / Query Params)"] --> B["2. Controller & REST Layer (movie-service / cinema-service)\n@Valid (@NotBlank/@NotEmpty), Clamp size, DTO & VIA_DTO"]
    B --> C["3. Spring AOP Proxy (@Transactional)\nChặn gọi ngoài (tránh Self-Invocation), mở TX, quản lý Rollback & Propagation"]
    C --> D["4. JPA / Hibernate & OSIV (open-in-view: false)\nPersistence Context (L1 Cache), Dirty Checking, Lazy Proxy, diệt N+1 (JOIN FETCH / BatchSize)"]
    D --> E["5. HikariCP Connection Pool\nCấp 1 Connection/TX; tránh giữ lâu qua HTTP/gRPC/ES và bẫy REQUIRES_NEW Deadlock"]
    E --> F["6. PostgreSQL Query Planner & Index\nB-Tree (Leftmost Prefix), Partial/Covering Index, đọc EXPLAIN (ANALYZE, BUFFERS)"]
    F --> G["7. PostgreSQL Storage Engine: MVCC & Locking\nTuple xmin/xmax + autovacuum, Isolation, @Version, FOR UPDATE SKIP LOCKED, UNIQUE"]
    H["0. Lúc Khởi Động App: Flyway + ddl-auto: validate\nV1__init.sql -> checksum -> lock đa pod -> Expand-and-Contract"] -.-> G
```

### Bảng Cheat Sheet 15 Khái Niệm Cốt Lõi (1 Dòng / 1 Vũ Khí)

| # | Khái niệm | Nhớ nhanh trong đúng 1 dòng |
|---|---|---|
| 1 | **Flyway + `ddl-auto: validate`** | Flyway giữ bản quyền sửa Schema có lịch sử; Hibernate chỉ kiểm tra khớp khi app khởi động, tuyệt đối cấm `update`. |
| 2 | **Expand-and-Contract** | Đổi cột/bảng không downtime khi K8s Rolling Update bằng 4 pha: Mở rộng → Ghi kép & Backfill → Chuyển đọc → Xóa cũ. |
| 3 | **`BIGSERIAL` vs `UUID`** | `BIGSERIAL` gọn 8 byte, tuần tự, hợp danh mục (`movie`, `showtime`); `UUID` chống đoán ID & tạo trước ở app, hợp giao dịch (`booking`, `payment`). |
| 4 | **`BigDecimal` & `TIMESTAMPTZ`** | Tiền bắt buộc dùng `NUMERIC`/`BigDecimal` + `RoundingMode` (cấm `double`); mốc thời gian dùng `TIMESTAMPTZ` (UTC), đổi múi giờ ở tầng ứng dụng. |
| 5 | **Persistence Context & Dirty Checking** | Bộ đệm trong phạm vi 1 Transaction tự theo dõi Entity `Managed` và tự sinh `UPDATE` lúc `flush()` mà không cần gọi `save()`. |
| 6 | **Lỗi N+1 & 4 cách diệt** | 1 query lấy N cha + N query lấy con; trị bằng `JOIN FETCH`, `@EntityGraph`, `@BatchSize`, hoặc DTO Projection. |
| 7 | **`open-in-view: false` (OSIV)** | Đóng Hibernate Session ngay khi rời `@Service`, không để Controller/JSON giữ kẹt HikariCP Connection trong lúc render. |
| 8 | **DTO & `PageSerializationMode.VIA_DTO`** | Cấm trả thẳng `@Entity` ra API; bật `VIA_DTO` ở Spring Boot 3.3+ để JSON phân trang ổn định, không phụ thuộc nội bộ `PageImpl`. |
| 9 | **Spring AOP Proxy & Self-Invocation** | `@Transactional` hoạt động qua lớp vỏ Proxy bọc quanh Bean; gọi `this.method()` trong cùng class sẽ đi đường tắt bỏ qua Proxy. |
| 10 | **`REQUIRES_NEW` & `AFTER_COMMIT`** | `REQUIRES_NEW` mượn thêm Connection thứ 2 (cẩn thận cạn Pool); mọi việc gọi Redis/WebSocket/ES phải đợi `AFTER_COMMIT`. |
| 11 | **B-Tree & Leftmost Prefix** | Composite Index `(A, B, C)` chỉ ăn từ trái sang phải (`A`, `A+B`, `A+B+C`), đặt cột so sánh `=` trước cột khoảng `>`/`BETWEEN`. |
| 12 | **Partial & Covering Index** | Partial Index (`WHERE ...`) chỉ lập mục lục tập con nóng (`outbox_event`); Covering Index chứa đủ cột `SELECT` để đạt `Index Only Scan`. |
| 13 | **`EXPLAIN (ANALYZE, BUFFERS)`** | Khám bệnh SQL thật bằng `actual time × loops`, `Rows Removed by Filter`, `shared hit/read`, và cảnh giác `external merge Disk`. |
| 14 | **MVCC & `autovacuum`** | PostgreSQL lưu nhiều phiên bản dòng (`xmin`/`xmax`) để đọc-ghi không chặn nhau; `autovacuum` dọn dòng chết chống phình bảng & wraparound. |
| 15 | **Optimistic vs Pessimistic vs `SKIP LOCKED`** | `@Version` kiểm tra lúc ghi (ít xung đột); `FOR UPDATE` khóa cứng lúc đọc (xung đột cao); `SKIP LOCKED` cho nhiều pod nhặt hàng đợi song song. |

---

## CHƯƠNG 2: Cách Tự Mock Interview Hiệu Quả (Dành Cho Người Mới)

Nhiều bạn hiểu bài trong đầu nhưng vào phòng phỏng vấn lại **bí từ hoặc nói lan man 3 phút không vào trọng tâm**. Hãy tập đúng quy trình **3 bước** với tài liệu này:

### Quy trình 3 bước tự luyện tại nhà (mỗi phiên 20 phút)
1. **Bước 1 — Đóng `<details>` và nói thành tiếng (QUAN TRỌNG NHẤT):** Đừng chỉ đọc thầm bằng mắt! Hãy bấm đồng hồ **30–45 giây**, nói to câu trả lời như đang đối diện Tech Lead (có thể ghi âm bằng điện thoại để nghe lại xem mình có bị ậm ừ hay lạc đề không).
2. **Bước 2 — Mở `<details>` chấm 3 tiêu chí:** So sánh xem mình đã đủ **3 phần**: *(1) Đúng bản chất không? (2) Có đủ từ khóa chuyên môn không? (3) Có gắn được ví dụ thật từ `cinema-booking` không?*
3. **Bước 3 — Tự tập đỡ câu Follow-up:** Tech Lead hiếm khi dừng ở câu đầu. Họ muốn biết bạn **hiểu thật hay học thuộc lòng**. Đọc câu hỏi vặn ở mục 🔥, ghi chú lại những câu mình còn ú ớ để ôn lại sau 2 ngày.

### Công thức trả lời "30 Giây Ăn Điểm" (Direct → Why → Real Project)
- **10 giây đầu — Trả lời thẳng (Direct):** Chốt luôn kết luận (*"Dạ có / Không / Em chọn cách X"*). Không vòng vo lịch sử.
- **10 giây giữa — Giải thích ngắn gọn cơ chế (Why):** Nêu đúng 1–2 từ khóa cốt lõi (*"Vì AOP Proxy...", "Vì Leftmost Prefix..."*).
- **10 giây cuối — Kéo về dự án thật (Real Project):** *"Trong dự án `cinema-booking` của em, ở bảng `outbox_event` / class `BookingExpiryService`, tụi em áp dụng cách này để..."*. Câu cuối này tách bạn hoàn toàn khỏi nhóm học vẹt lý thuyết!

### Khi gặp câu KHÔNG BIẾT, nói sao để VẪN ghi điểm?
> ❌ **Tuyệt đối không:** Chém gió bừa (Tech Lead nhận ra sau 3 giây và trừ sạch điểm trung thực) hoặc im lặng bảo *"Em không biết ạ"* rồi thôi.
>
> ✅ **Kịch bản gỡ điểm chuẩn Senior:**
> *"Câu cụ thể về [X] hiện em chưa từng trực tiếp gặp trên dự án nên chưa nắm chắc 100%, nhưng dựa trên nguyên lý [Y liên quan] em hiểu thì khả năng cao nó hoạt động theo hướng [...]. Nếu gặp ngoài thực tế, em sẽ kiểm chứng bằng cách [đọc log / chạy EXPLAIN / đọc docs Postgres phần Z]."*
> → Nhà tuyển dụng cực kỳ thích thái độ **trung thực + có tư duy khoanh vùng vấn đề**.

---

## CHƯƠNG 3: Bộ 25 Câu Hỏi Phỏng Vấn Kinh Điển (5 Nhóm × 5 Câu)

> **Quy tắc:** Đọc câu hỏi → Tự nói to trong 30 giây → Bấm mở `<details>` để đối chiếu 3 tầng đáp án.

---

### NHÓM A: Flyway & Thiết Kế Schema (Câu 1 – 5)

#### Câu 1: Tại sao trên Production phải dùng Flyway kết hợp `spring.jpa.hibernate.ddl-auto: validate` mà cấm `update`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `ddl-auto: update` giống việc giao chìa khóa nhà cho thợ tự ý đập tường xây lại mỗi lần bạn mở cửa — không ghi sổ, không hoàn tác được, mà còn đập thiếu (đổi tên biến Java thành tạo thêm cột mới thay vì đổi tên cột cũ). Còn Flyway + `validate` giống việc mọi bản vẽ sửa nhà phải được duyệt trước theo số thứ tự (`V1`, `V2`), xong xuôi thợ kiểm định (`validate`) mới đối chiếu lại xem nhà thật có khớp bản vẽ không.
2. 🎯 **Câu trả lời mẫu 30s:** *"Em tuyệt đối không dùng `ddl-auto: update` trên Production vì Hibernate không hỗ trợ rollback, không kiểm soát được việc xóa/đổi tên cột, không tối ưu được Index/Constraint phức tạp và dễ gây lock bảng khi nhiều pod cùng khởi động. Chuẩn trong dự án `cinema-booking` của em là dùng **Flyway** chạy các script SQL đánh phiên bản (`V1__init.sql`, `V2__seed.sql`) trước, rồi cấu hình Hibernate **`ddl-auto: validate`** để đối chiếu `@Entity` với schema thực tế — lệch là fail-fast ngay lúc khởi động."*
3. 🔥 **Tech Lead hỏi vặn:** *"Thế sao không để `ddl-auto: none` cho nhanh luôn, cần gì `validate`?"*
   → **Đỡ đòn:** *"`none` chỉ tắt kiểm tra lúc khởi động nên nếu Dev quên viết cột mới trong Flyway hoặc đặt sai kiểu dữ liệu, app vẫn lên bình thường rồi đợi tới lúc khách gọi API mới nổ lỗi 500 trên Production. `validate` chỉ tốn vài trăm mili-giây lúc startup nhưng bắt sạch lỗi lệch schema ngay trên CI/CD và staging."*

</details>

#### Câu 2: Flyway quản lý lịch sử bằng bảng nào? Nếu lỡ sửa file `V1__init.sql` đã chạy rồi thì chuyện gì xảy ra và xử lý ra sao?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mỗi lần Flyway chạy 1 file SQL, nó đóng dấu vân tay (`checksum` dạng mã băm) của file đó vào cuốn sổ nhật ký tên `flyway_schema_history`. Lần sau khởi động lại, Flyway đo lại vân tay file hiện tại — nếu bạn lén sửa dù chỉ 1 dấu cách trong `V1`, vân tay lệch ngay lập tức và Flyway từ chối cho app chạy để bảo vệ sự đồng nhất giữa các môi trường.
2. 🎯 **Câu trả lời mẫu 30s:** *"Flyway lưu lịch sử trong bảng **`flyway_schema_history`** kèm cột **`checksum`** (CRC32). Nếu sửa file `V1` đã được apply, app sẽ chết ngay lúc startup với lỗi **`Validate failed: Migration checksum mismatch`**. Nguyên tắc vàng là **file migration đã merge/deploy là bất biến (immutable)** — muốn sửa schema phải tạo file mới `V3__...sql`. Chỉ ở máy local dev mới được phép reset DB sạch để chạy lại từ đầu."*
3. 🔥 **Tech Lead hỏi vặn:** *"Khi deploy Kubernetes với 3 pod `booking-service` bật cùng một giây, làm sao 3 pod không chạy đè `V3__...sql` lên nhau?"*
   → **Đỡ đòn:** *"Flyway tự dùng cơ chế **database lock** (trên PostgreSQL là Advisory Lock / khóa bảng `flyway_schema_history`). Pod đến trước lấy khóa và chạy `V3`, hai pod còn lại chờ khóa nhả ra rồi thấy `V3` đã có trong bảng lịch sử nên bỏ qua và khởi động bình thường."*

</details>

#### Câu 3: Cần đổi tên một cột trên bảng có traffic liên tục trong Kubernetes Rolling Update mà KHÔNG được downtime. Bạn làm thế nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Trong lúc cập nhật cuốn chiếu (Rolling Update), có khoảng vài phút **Pod bản cũ và Pod bản mới chạy song song** trên cùng 1 Database. Nếu bạn chạy thẳng `ALTER TABLE ... RENAME COLUMN` ngay lập tức, Pod bản cũ vẫn hỏi tên cột cũ và nổ lỗi hàng loạt! Cách làm là **bắc cầu 2 làn (Expand-and-Contract)**: mở thêm làn mới trước, đi song song cả 2 làn cho đến khi xe cũ rút hết rồi mới tháo làn cũ.
2. 🎯 **Câu trả lời mẫu 30s:** *"Em áp dụng mẫu **Expand-and-Contract (Parallel Change)** gồm 4 bước qua nhiều bản deploy nhỏ: **(1) Expand:** Flyway thêm cột mới `NULLABLE` (không xóa cột cũ); **(2) Dual-Write & Backfill:** Deploy code mới ghi đồng thời cả cột cũ lẫn mới, chạy batch copy dữ liệu cũ sang cột mới theo từng lô nhỏ; **(3) Switch Read:** Deploy code chuyển hẳn sang đọc cột mới và ngừng ghi cột cũ; **(4) Contract:** Khi chắc chắn không còn pod bản cũ nào chạy, chạy Flyway xóa cột cũ."*
3. 🔥 **Tech Lead hỏi vặn:** *"Khi backfill 10 triệu dòng từ cột cũ sang cột mới, bạn chạy 1 lệnh `UPDATE booking SET new_col = old_col;` cho gọn được không?"*
   → **Đỡ đòn:** *"Tuyệt đối không ạ! Một câu `UPDATE` 10 triệu dòng sẽ khóa hàng loạt dòng, làm phình WAL, tạo 10 triệu dead tuples gây nghẽn `autovacuum` và làm chậm toàn bộ traffic thật. Em sẽ backfill theo **từng batch nhỏ 1.000–5.000 dòng** (theo khóa chính / cursor), nghỉ vài chục mili-giây giữa các batch."*

</details>

#### Câu 4: Khi nào chọn khóa chính `BIGSERIAL` (auto-increment), khi nào chọn `UUID`? Giải thích bằng chính schema `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `BIGSERIAL` giống số thứ tự bốc ở ngân hàng (`1, 2, 3...`): nhỏ gọn, xếp nối đuôi gọn gàng nên tra cứu rất nhanh, nhưng ai nhìn số `1050` cũng đoán được hôm nay quán mới bán khoảng 1.050 đơn và dễ thử gõ `1049` để soi đơn người khác. Còn `UUID` giống mã số ngẫu nhiên 128-bit: không ai đoán nổi, app tự sinh ra trước khi gửi xuống DB cũng không sợ trùng, nhưng to gấp đôi và vì ngẫu nhiên (UUIDv4) nên chèn vào cây B-Tree dễ làm tách trang đĩa.
2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `cinema-booking`, em phân tách rõ 2 nhóm: các bảng danh mục đọc nhiều như `movie`, `cinema`, `hall`, `seat`, `showtime` dùng **`BIGSERIAL`** (8 byte, tăng tuần tự nên B-Tree gọn, không bị page split); còn các bảng giao dịch & sự kiện phân tán như `booking`, `payment`, `outbox_event` dùng **`UUID`** (16 byte) để chống lộ sản lượng/IDOR trên URL và cho phép tầng ứng dụng sinh ID trước (hữu ích cho Saga, Idempotency và Redis hold key)."*
3. 🔥 **Tech Lead hỏi vặn:** *"Dùng UUIDv4 làm Primary Key trên bảng `booking` hàng chục triệu dòng có nhược điểm hiệu năng gì? Có giải pháp nào khắc phục không?"*
   → **Đỡ đòn:** *"UUIDv4 hoàn toàn ngẫu nhiên nên mỗi lần `INSERT` phải nhảy vào giữa cây B-Tree gây **index fragmentation (page split)** và tốn random I/O. Giải pháp hiện đại là dùng **UUIDv7** (hoặc ULID) — giữ chuẩn 128-bit nhưng gắn timestamp ở đầu nên tăng gần như tuần tự, kết hợp được cả ưu điểm bảo mật của UUID lẫn tốc độ ghi của `BIGSERIAL`."*

</details>

#### Câu 5: Vì sao giá vé phải lưu bằng `NUMERIC`/`BigDecimal` (cấm `double`), và mốc thời gian phải lưu `TIMESTAMPTZ`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `double`/`float` tính số theo hệ nhị phân nên ngay cả phép cộng đơn giản `0.1 + 0.2` trong máy tính cũng ra `0.30000000000000004` — tính tiền vé mà lệch lẻ như thế là kế toán "khóc thét"! Còn `TIMESTAMP` không có múi giờ giống việc ghi *"chiếu lúc 20:00"* mà không ghi rõ giờ Việt Nam hay giờ UTC — đổi server sang AWS Singapore/US một cái là toàn bộ lịch chiếu lệch 7 tiếng.
2. 🎯 **Câu trả lời mẫu 30s:** *"Với tiền tệ, em luôn dùng **`NUMERIC` ở PostgreSQL** (`NUMERIC(12, 0)` cho `showtime.base_price`, `NUMERIC(15, 2)` cho `booking.total_amount`) ánh xạ sang **`BigDecimal`** trong Java, kèm quy chuẩn làm tròn rõ ràng như `setScale(0, RoundingMode.HALF_UP)` trong `ShowtimeService` và so sánh bằng `compareTo()` thay vì `equals()`. Với thời điểm sự kiện (`start_time`, `expires_at`), em luôn dùng **`TIMESTAMPTZ`** (ánh xạ `Instant` trong Java) để lưu chuẩn UTC, chỉ chuyển sang `ZoneId.of("Asia/Ho_Chi_Minh")` khi lọc theo ngày hiển thị cho người dùng."*
3. 🔥 **Tech Lead hỏi vặn:** *"Tại sao vừa nãy bạn bảo so sánh `BigDecimal` nên dùng `compareTo()` thay vì `equals()`?"*
   → **Đỡ đòn:** *"Vì `new BigDecimal("100.0").equals(new BigDecimal("100.00"))` trả về **`false`** do khác `scale` (1 vs 2), trong khi `compareTo()` chỉ so sánh giá trị toán học nên trả về **`0`** (bằng nhau). Ngoài ra luôn khởi tạo từ `String` (`new BigDecimal("0.1")`) chứ không truyền `double` vào constructor."*

</details>

---

### NHÓM B: JPA / Hibernate & REST / Validation (Câu 6 – 10)

#### Câu 6: Persistence Context & Dirty Checking hoạt động thế nào? `flush()` khác `commit()` ở điểm nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hãy tưởng tượng **Persistence Context** (First-Level Cache) là cái bàn làm việc riêng của 1 Transaction. Khi bạn lấy một hồ sơ (`Entity`) từ tủ (DB) đặt lên bàn (trạng thái `Managed`), Hibernate tự chụp lại 1 bản photocopy gốc (snapshot). Lúc chuẩn bị đóng giao dịch, nó so bản bạn vừa sửa với bản photocopy (**Dirty Checking**) — thấy chỗ nào khác thì tự gửi câu `UPDATE` xuống DB mà bạn không cần gọi `save()`. Còn `flush()` chỉ là đẩy câu SQL xuống DB tạm giữ trong giao dịch, còn `commit()` mới là ký duyệt chốt hạ vĩnh viễn!
2. 🎯 **Câu trả lời mẫu 30s:** *"Persistence Context là bộ nhớ đệm cấp 1 gắn theo vòng đời 1 Transaction, quản lý 4 trạng thái Entity (`Transient`, `Managed`, `Detached`, `Removed`). Với Entity đang `Managed`, Hibernate tự phát hiện thay đổi nhờ **Dirty Checking** và tự sinh `UPDATE` lúc flush. Khác biệt cốt lõi là **`flush()`** chỉ đồng bộ câu SQL từ bộ nhớ xuống DB (vẫn có thể rollback và transaction khác chưa thấy), còn **`commit()`** mới chốt giao dịch bền vững vào DB — ví dụ trong `BookingExpiryService`, tụi em gọi `saveAndFlush()` để ép kiểm tra `@Version` ngay lập tức trước khi ghi outbox."*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu trong vòng lặp mình load 50.000 Entity bằng JPA để cập nhật trong 1 Transaction, Persistence Context gây ra vấn đề gì?"*
   → **Đỡ đòn:** *"Toàn bộ 50.000 Entity cùng 50.000 bản snapshot gốc bị giữ chặt trong RAM cho tới lúc commit, dễ gây **`OutOfMemoryError`** và làm Dirty Checking duyệt cực chậm. Cách xử lý là chia batch (VD 500 dòng/lần) rồi gọi `entityManager.flush()` và `entityManager.clear()`, hoặc dùng Bulk Update JPQL / `JdbcTemplate`."*

</details>

#### Câu 7: Hibernate Proxy hoạt động ra sao và vì sao CẤM dùng `@Data` (Lombok) mặc định trên JPA `@Entity`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Khi bạn đánh dấu quan hệ `@ManyToOne(fetch = LAZY)` (như `Showtime → Hall`), Hibernate không đi lấy luôn `Hall` từ DB mà nhét vào đó một **"hình nộm" (Proxy)** do ByteBuddy tạo ra chỉ biết mỗi `hall_id`. Chỉ khi nào bạn gọi `hall.getName()`, hình nộm mới chạy xuống DB lấy dữ liệu thật. Nếu bạn gắn `@Data` của Lombok, nó tự sinh `toString()` và `equals()` chạm vào TẤT CẢ các field — vô tình chọc vào mọi hình nộm gây bắn SQL loạn xạ hoặc chết `LazyInitializationException`!
2. 🎯 **Câu trả lời mẫu 30s:** *"Hibernate dùng **ByteBuddy** tạo subclass Proxy ở runtime để thực hiện Lazy Loading. Em không bao giờ gắn `@Data` lên `@Entity` vì 3 lý do: (1) `@ToString` mặc định kéo theo field `LAZY` gây truy vấn thừa hoặc `LazyInitializationException` khi log; (2) `@EqualsAndHashCode` dùng toàn bộ field làm thay đổi `hashCode()` sau khi Entity được cấp `id` (làm mất object trong `HashSet`) hoặc gây vòng lặp vô hạn quan hệ 2 chiều; (3) sinh setter cho cả `id`/`version`. Thay vào đó em dùng `@Getter`/`@Setter` chọn lọc, cẩn thận `@Builder.Default` khi dùng `@Builder` (như `Movie.java`), và viết `equals`/`hashCode` an toàn theo business key hoặc Hibernate proxy-safe id."*
3. 🔥 **Tech Lead hỏi vặn:** *"Trong `Movie.java` có field `List<String> genres = new ArrayList<>()` kèm `@Builder`. Nếu quên gắn `@Builder.Default` thì chuyện gì xảy ra?"*
   → **Đỡ đòn:** *"Lombok `@Builder` sẽ bỏ qua giá trị khởi tạo `new ArrayList<>()`, khiến `Movie.builder().title("...").build().getGenres()` bị **`null`** — khi gọi `.add()` sẽ nổ **`NullPointerException`** ngay lập tức!"*

</details>

#### Câu 8: Lỗi N+1 Query là gì? Nêu 4 cách xử lý và 2 cái bẫy chết người khi dùng `JOIN FETCH`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Bạn cần xem danh sách 50 suất chiếu kèm tên phòng chiếu. Thay vì đi siêu thị 1 chuyến mua đủ cả hai, Hibernate đi 1 chuyến lấy 50 suất chiếu (`1` query), rồi với MỖI suất chiếu lại chạy xe ra siêu thị hỏi tên phòng thêm 1 lần nữa (`50` query) → tổng cộng **51 chuyến (`N + 1`)**! Khi trang web đông khách, DB ngập trong hàng nghìn câu SQL nhỏ li ti.
2. 🎯 **Câu trả lời mẫu 30s:** *"N+1 xảy ra khi 1 query lấy N bản ghi cha rồi vòng lặp truy cập quan hệ `LAZY` (hoặc `EAGER` qua JPQL) bắn thêm N query con. Có **4 cách xử lý**: (1) **`JOIN FETCH`** trong JPQL (như `findByIdWithHallAndCinema` ở `cinema-service`); (2) **`@EntityGraph`**; (3) **`@BatchSize(size = 50)`** gom N query thành `IN (...)` (như `Movie.genres` ở `movie-service`); (4) **DTO Projection** chỉ `SELECT` đúng cột cần. Hai bẫy lớn của `JOIN FETCH` là: fetch cùng lúc từ **2 `List` (`@OneToMany`) trở lên** sẽ nổ **`MultipleBagFetchException`**, và dùng **`JOIN FETCH` trên quan hệ 1-N kèm `Pageable`** sẽ bị Hibernate cảnh báo **`HHH90003004`** — kéo toàn bộ bảng lên RAM để phân trang!"*
3. 🔥 **Tech Lead hỏi vặn:** *"Vậy khi vừa muốn lấy danh sách `Booking` có phân trang (`Pageable`), vừa muốn lấy danh sách `BookingSeat` con mà không bị N+1 lẫn `HHH90003004`, bạn làm thế nào?"*
   → **Đỡ đòn:** *"Em tách thành **2 bước chuẩn Production**: Bước 1 query phân trang chỉ lấy danh sách **`List<UUID> ids`** của trang hiện tại (SQL có `LIMIT/OFFSET` thật trên DB); Bước 2 dùng `JOIN FETCH` với `WHERE b.id IN (:ids)` — hoặc bật `@BatchSize` trên collection con. Tốn đúng 2 câu SQL gọn nhẹ, không bao giờ tràn RAM!"*

</details>

#### Câu 9: `spring.jpa.open-in-view` (OSIV) là gì? Tại sao Spring Boot mặc định bật `true` nhưng Production nên tắt `false`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mặc định Spring Boot bật `open-in-view: true` để "chiều" người mới: nó giữ nguyên Hibernate Session (và **mượn luôn 1 DB Connection từ HikariCP**) xuyên suốt từ lúc request vào Controller cho tới lúc serialize xong JSON trả về client. Khổ nỗi nếu Controller có gọi thêm dịch vụ ngoài chậm 2 giây hoặc mạng khách yếu, kết nối DB quý giá vẫn bị giữ khư khư chẳng làm gì!
2. 🎯 **Câu trả lời mẫu 30s:** *"OSIV giữ Persistence Context mở suốt vòng đời HTTP request ở tầng Web, giúp tránh `LazyInitializationException` khi Jackson đọc quan hệ `LAZY`, nhưng đánh đổi cực đắt: **giữ kẹt Connection trong HikariCP Pool** ngay cả khi nghiệp vụ DB đã xong, và âm thầm bắn thêm SQL ngay lúc render JSON. Trong toàn bộ service của `cinema-booking`, em tắt **`spring.jpa.open-in-view: false`**, tải đủ dữ liệu trong `@Service` bằng `JOIN FETCH`/DTO và luôn map sang **DTO (`MovieDto`, `ShowtimeDto`)** trước khi rời Transaction — tuyệt đối không trả thẳng `@Entity` ra Controller."*
3. 🔥 **Tech Lead hỏi vặn:** *"Tắt OSIV rồi, ngoài chuyện tránh `LazyInitializationException`, còn lý do gì khác khiến ta cấm trả thẳng `@Entity` từ `@RestController`?"*
   → **Đỡ đòn:** *"Còn 3 rủi ro lớn nữa: (1) **Lộ dữ liệu nhạy cảm** (trường nội bộ, mật khẩu, version); (2) **Vòng lặp JSON vô hạn** (`StackOverflowError`) với quan hệ hai chiều; (3) **Phá vỡ hợp đồng API (API Contract)** — chỉ cần đổi tên 1 cột DB là Frontend chết ngay. Map sang `record` DTO tách biệt hoàn toàn API khỏi cấu trúc bảng."*

</details>

#### Câu 10: Phân biệt `@NotNull`, `@NotEmpty`, `@NotBlank` và giải thích vì sao Spring Boot 3.3+ khuyến nghị `PageSerializationMode.VIA_DTO`?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Ba annotation validate giống 3 mức gác cổng nghiêm ngặt tăng dần: `@NotNull` chỉ cấm "không có gì" (`null`); `@NotEmpty` cấm cả "hộp rỗng" (`""`, `[]`); còn `@NotBlank` (chỉ dành cho `String`) gắt nhất — cấm luôn chuỗi chỉ toàn dấu cách `"   "`. Còn `VIA_DTO` giúp đóng gói kết quả phân trang vào một khuôn JSON chuẩn, đẹp và cố định, thay vì bê nguyên cái hộp nội bộ `PageImpl` rườm rà của Spring ra cho Frontend.
2. 🎯 **Câu trả lời mẫu 30s:** *"`@NotNull` chỉ kiểm tra khác `null` (dùng cho `Integer`, `BigDecimal`, `LocalDate`); `@NotEmpty` kiểm tra khác `null` và `size/length > 0` (dùng cho `List`, `Set`, `Map`); **`@NotBlank`** dùng cho `String`, kiểm tra `trim().length() > 0`. Trong `MovieRequest` của `cinema-booking`, tụi em còn dùng **Container Element Validation** `List<@NotBlank String> genres` để chặn từng phần tử trắng bên trong list. Về phân trang, Spring Boot 3.3+ cảnh báo khi serialize trực tiếp `PageImpl` vì cấu trúc JSON nội bộ không ổn định — nên ở `WebConfig.java`, em cấu hình `@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)` để Spring tự bọc qua `PagedModel`, chỉ xuất `content` và `page` cực gọn."*
3. 🔥 **Tech Lead hỏi vặn:** *"`@Valid` (Jakarta) khác `@Validated` (Spring) ở điểm nào? Khi nào bắt buộc dùng `@Validated`?"*
   → **Đỡ đòn:** *"`@Valid` hỗ trợ **validate lồng nhau (nested object)** trong Request Body nhưng không hỗ trợ **Validation Groups**. `@Validated` của Spring hỗ trợ Validation Groups (VD: nhóm `OnCreate` vs `OnUpdate`) và dùng ở cấp **class** để kích hoạt validate tham số `@RequestParam`/`@PathVariable` trên Controller hoặc method của `@Service`."*

</details>

---

### NHÓM C: `@Transactional` Chuyên Sâu (Câu 11 – 15)

#### Câu 11: `@Transactional` hoạt động dưới nắp capo ra sao? Giải thích lỗi Self-Invocation (`this.method()`) và cách sửa!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `@Transactional` hoạt động nhờ một **"anh bảo vệ đứng ở cổng" (Spring AOP Proxy)** bọc quanh Bean của bạn. Ai từ ngoài đi qua cổng gọi hàm `A()`, anh bảo vệ sẽ mở Transaction trước rồi mới cho vào. Nhưng nếu bên trong hàm `A()`, bạn tự gọi `this.B()` — tức là đi cửa sau bên trong nhà — thì **không hề đi qua cổng bảo vệ**, nên `@Transactional` gắn trên `B()` bị vô hiệu hoàn toàn!
2. 🎯 **Câu trả lời mẫu 30s:** *"Spring tạo **AOP Proxy** (mặc định CGLIB subclass trong Spring Boot) bọc quanh Bean có `@Transactional`, nhờ `TransactionInterceptor` và `PlatformTransactionManager` mở/commit/rollback TX và lưu ngữ cảnh vào `ThreadLocal` (`TransactionSynchronizationManager`). Vì cơ chế Proxy này, gọi nội bộ **`this.method()` (Self-Invocation)**, gắn lên hàm `private`/`final`/`static`, hoặc nhảy sang thread khác (`@Async`/`CompletableFuture`) đều **không có tác dụng**. Cách sửa chuẩn nhất là **tách sang Bean riêng** (như `BookingSagaService` gọi `BookingSagaTxService` trong `cinema-booking`) hoặc dùng `TransactionTemplate`."*
3. 🔥 **Tech Lead hỏi vặn:** *"Sao không tự inject chính bean đó (`@Lazy @Autowired`) vào trong class cho nhanh thay vì tách class?"*
   → **Đỡ đòn:** *"Tự inject gây vòng lặp phụ thuộc (circular dependency) và là code smell che giấu việc một class đang ôm quá nhiều trách nhiệm (vi phạm Single Responsibility). Tách ra một service chuyên ranh giới transaction (như `BookingSagaTxService`) vừa sạch kiến trúc, vừa dễ viết Unit Test và retry ngoài transaction."*

</details>

#### Câu 12: Khi nào `@Transactional` TỰ ĐỘNG rollback, khi nào KHÔNG rollback? Bẫy `try/catch` nuốt lỗi là gì?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mặc định Spring chỉ cuống cuồng hủy giao dịch (rollback) khi gặp lỗi bất ngờ không lường trước (`RuntimeException` và `Error`). Còn lỗi đã khai báo (`Checked Exception` như `IOException`, `SQLException`) thì Spring nghĩ *"chắc lập trình viên có chủ ý xử lý rồi"* nên nó... **vẫn COMMIT dữ liệu**! Tương tự, nếu bạn dùng `try/catch` bắt mất lỗi bên trong hàm mà không ném lại, anh bảo vệ Proxy đứng ngoài cổng thấy hàm kết thúc êm đẹp nên cũng **COMMIT luôn**!
2. 🎯 **Câu trả lời mẫu 30s:** *"Theo mặc định của Spring, `@Transactional` chỉ tự rollback với **Unchecked Exception** (`RuntimeException`, `Error`) và **KHÔNG rollback với Checked Exception** (`Exception`). Để an toàn với cả Checked Exception, cần khai báo rõ **`@Transactional(rollbackFor = Exception.class)`**. Đồng thời, tuyệt đối cẩn thận bẫy `try/catch` nuốt lỗi — nếu bắt lỗi để ghi log mà vẫn muốn hủy DB, bắt buộc phải **re-throw** hoặc gọi `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()`."*
3. 🔥 **Tech Lead hỏi vặn:** *"Thế nếu ở đầu hàm em đã gọi `repo.save(entity)` rồi mới gặp `RuntimeException` ở dòng cuối, dữ liệu có bị lưu lỡ vào DB không?"*
   → **Đỡ đòn:** *"Không ạ! Dù Hibernate có thể đã `flush()` câu `INSERT` xuống DB trong cùng phiên đó, vì nằm trong cùng một Database Transaction nên khi `RuntimeException` thoát qua Proxy, Spring gọi `ROLLBACK` trên kết nối PostgreSQL — toàn bộ thay đổi chưa commit đều bị hủy sạch."*

</details>

#### Câu 13: `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only` xảy ra khi nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hàm cha `A` mở 1 giao dịch chung rồi gọi hàm con `B` (cùng chung 1 giao dịch `REQUIRED`). Hàm con `B` bị lỗi ném `RuntimeException` → Proxy của `B` lặng lẽ đóng dấu đỏ **"HỦY GIAO DỊCH NÀY (`rollback-only`)"** lên tờ phiếu chung. Sau đó hàm cha `A` dùng `try/catch` nuốt lỗi của `B` và hồn nhiên đi tiếp tới cuối hàm đòi `COMMIT`. Lúc chốt sổ, Spring nhìn thấy con dấu đỏ bèn nổi giận ném `UnexpectedRollbackException`!
2. 🎯 **Câu trả lời mẫu 30s:** *"Lỗi này xảy ra khi 2 method ở 2 Bean khác nhau cùng dùng **`Propagation.REQUIRED`** (dùng chung 1 Physical Transaction): method con ném `RuntimeException` nên Proxy của nó đánh dấu giao dịch chung là **`rollback-only`**, nhưng method cha lại `try/catch` nuốt lỗi và cố hoàn thành bình thường. Tới lúc Proxy cha thực hiện `commit()`, Spring phát hiện cờ `rollback-only` nên ném **`UnexpectedRollbackException`** và hủy toàn bộ cả cha lẫn con."*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu hàm con chỉ là việc phụ (VD: ghi log audit hoặc gửi thông báo lỗi) và bạn thật sự muốn hàm con thất bại KHÔNG làm chết giao dịch cha, bạn sửa thế nào?"*
   → **Đỡ đòn:** *"Có 3 cách tùy ngữ cảnh: (1) Đẩy việc phụ ra **sau khi cha commit** (`@TransactionalEventListener(AFTER_COMMIT)` hoặc Outbox); (2) Tách hàm con sang **`Propagation.REQUIRES_NEW`** (hoặc `NESTED` dùng savepoint nếu hỗ trợ) để lỗi của con chỉ rollback giao dịch riêng của con; (3) Nếu hàm con không cần DB rollback, khai báo `noRollbackFor` cho loại exception nghiệp vụ đó."*

</details>

#### Câu 14: `Propagation.REQUIRES_NEW` hoạt động thế nào và tại sao nó có thể gây **HikariCP Connection Pool Deadlock** làm treo toàn bộ hệ thống?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Giả sử quán ăn chỉ có **10 cái bàn** (HikariCP `maximum-pool-size = 10`). Đúng lúc 10 vị khách (10 thread) đang ngồi chiếm đủ cả 10 bàn (`TX cha`), cả 10 người đồng loạt đòi: *"Cho tôi thêm 1 cái bàn mới riêng biệt (`REQUIRES_NEW`) tôi ăn xong món phụ rồi tôi mới trả bàn cũ!"*. Không còn bàn trống nào, không ai chịu đứng dậy trả bàn cũ → cả 10 người ngồi đợi nhau tới hết giờ (`30s timeout`) và sập toàn bộ quán!
2. 🎯 **Câu trả lời mẫu 30s:** *"`REQUIRES_NEW` **tạm treo (suspend)** Transaction cha hiện tại và mở một **Physical Transaction + DB Connection hoàn toàn mới** — commit/rollback độc lập với cha (ví dụ trong `payment-service`, `JdbcIdempotencyStore` dùng `TransactionTemplate` với `REQUIRES_NEW` để đặt cọc/xóa khóa `idempotency_key` ngay lập tức). Rủi ro chí mạng là **Pool Starvation/Deadlock**: mỗi luồng lúc đó giữ cùng lúc **2 Connection**; nếu lượng request đồng thời ≥ `maximum-pool-size`, toàn bộ pool bị TX cha chiếm hết và đồng loạt chờ Connection thứ 2 cho `REQUIRES_NEW` dẫn đến timeout hàng loạt."*
3. 🔥 **Tech Lead hỏi vặn:** *"Làm sao phòng tránh Deadlock này khi bắt buộc phải dùng `REQUIRES_NEW`?"*
   → **Đỡ đòn:** *"Thứ nhất, thiết kế để **không lồng `REQUIRES_NEW` bên trong TX cha** nếu tách ra gọi nối tiếp được (như `IdempotencyService` gọi `tryReserve()` TRƯỚC khi mở TX nghiệp vụ chính). Thứ hai, nếu bất khả kháng phải lồng, số connection của pool tối thiểu phải lớn hơn `số thread đồng thời × độ sâu lồng`, hoặc tách DataSource pool riêng."*

</details>

#### Câu 15: Vì sao tuyệt đối tránh gọi mạng (HTTP/gRPC/Redis/Elasticsearch) bên trong `@Transactional`, và cách dùng `AFTER_COMMIT` đúng chuẩn?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Mở `@Transactional` nghĩa là bạn đang **giữ chìa khóa 1 DB Connection và khóa các dòng dữ liệu vừa sửa**. Nếu trong lúc đó bạn gọi sang API đối tác mất 3 giây mới trả về, Connection DB ngồi chơi xơi nước 3 giây (chỉ cần 10 request là cạn sạch Pool!). Chưa kể nếu bạn đã xóa cache Redis hoặc bắn WebSocket báo *"Ghế đã trống"* trước khi DB commit, lỡ dòng cuối DB bị rollback là Redis với DB **lệch nhau hoàn toàn**!
2. 🎯 **Câu trả lời mẫu 30s:** *"Gọi network I/O bên trong `@Transactional` gây 2 thảm họa: **cạn kiệt HikariCP Connection Pool** (giữ connection chờ mạng) và **lệch trạng thái giữa DB với hệ thống ngoài** nếu DB rollback sau đó. Chuẩn trong `cinema-booking` là thu gọn `@Transactional` chỉ bọc phần đọc/ghi DB, còn side-effect (nhả ghế Redis, đẩy WebSocket, sync Elasticsearch) được đăng ký chạy sau khi DB commit thành công bằng **`TransactionSynchronizationManager.registerSynchronization(... afterCommit)`** (trong `BookingExpiryService`) hoặc **`@TransactionalEventListener(phase = AFTER_COMMIT)`** (trong `MovieIndexSyncListener`). Với sự kiện quan trọng không được phép mất như Kafka, em dùng **Transactional Outbox**."*
3. 🔥 **Tech Lead hỏi vặn:** *"Bạn có phát hiện chỗ nào ngay trong `movie-service` hoặc `cinema-service` hiện tại đang vi phạm quy tắc này không?"*
   → **Đỡ đòn:** *"Dạ có — đây chính là 2 điểm em đã note khi code review dự án: (1) Ở `MovieService`, `search()` đang gắn `@Transactional(readOnly = true)` bọc ngoài lời gọi Elasticsearch, và `cacheService.evictMovieAndLists()` đang gọi trước khi transaction commit; (2) Ở `ShowtimeService.create()`, lời gọi Feign `movieCatalogGateway.getMovieOrThrow()` đang nằm trong `@Transactional`. Hướng cải thiện là đẩy network call ra trước TX và đưa cache evict sang `AFTER_COMMIT`."* *(Câu trả lời ghi điểm tuyệt đối Senior!)*

</details>

---

### NHÓM D: PostgreSQL Index & `EXPLAIN ANALYZE` (Câu 16 – 20)

#### Câu 16: Index B-Tree và quy tắc **Leftmost Prefix** hoạt động ra sao? Thứ tự cột trong Composite Index nên đặt thế nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hãy tưởng tượng cuốn **danh bạ điện thoại** được xếp theo thứ tự **`(Họ, Tên)`**. Nếu tìm người tên *"Nguyễn An"* (có cả Họ + Tên) hoặc tất cả người họ *"Nguyễn"* (chỉ có Họ) thì tra cực nhanh! Nhưng nếu bạn chỉ biết tên *"An"* mà không biết Họ, bạn phải lật từng trang từ đầu đến cuối — đó chính là **Leftmost Prefix (tiền tố ngoài cùng bên trái)**.
2. 🎯 **Câu trả lời mẫu 30s:** *"B-Tree Index lưu khóa theo thứ tự tăng dần giúp tìm kiếm `O(log n)` cho `=`, `<`, `>`, `BETWEEN`, `ORDER BY` và `LIKE 'abc%'`. Với Composite Index `(A, B, C)`, PostgreSQL chỉ tận dụng tốt từ cột trái sang phải (`A`, `A+B`, `A+B+C`), nên trong `cinema-service`, ngoài `idx_showtime_movie_start (movie_id, start_time)`, tụi em phải tạo thêm `idx_showtime_start_time (start_time)` cho trường hợp user chỉ lọc theo ngày. Quy tắc chọn thứ tự cột vàng là: **cột so sánh bằng (`=`) đặt trước, cột so sánh khoảng (`>`/`<`/`BETWEEN`) hoặc `ORDER BY` đặt sau**."*
3. 🔥 **Tech Lead hỏi vặn:** *"Trong `booking-service/V1__init.sql`, bảng `sold_seat` vừa có `UNIQUE (showtime_id, seat_code)` vừa có `CREATE INDEX idx_sold_seat_showtime ON sold_seat (showtime_id)`. Bạn thấy có gì bất ổn không?"*
   → **Đỡ đòn:** *"Đó là **Redundant Index (Index dư thừa)** ạ! Ràng buộc `UNIQUE (showtime_id, seat_code)` tự động tạo một B-Tree Index có `showtime_id` đứng đầu (Leftmost Prefix), nên nó đã phục vụ sẵn mọi truy vấn `WHERE showtime_id = ?`. Giữ thêm `idx_sold_seat_showtime` chỉ làm tốn dung lượng và chậm thao tác `INSERT/UPDATE` — hoàn toàn có thể xóa bỏ."*

</details>

#### Câu 17: Phân biệt **Partial Index**, **Covering Index** và **Expression Index** — cho ví dụ thật trong `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Partial Index:** Thư viện có 10 triệu cuốn sách nhưng bạn chỉ lập mục lục riêng cho **50 cuốn sách mới nhập chưa phân loại** → mục lục bé xíu nằm gọn trong RAM!
   - **Covering Index:** Mục lục ghi luôn cả tiêu đề + giá bìa + số trang, nên bạn xem xong ngay tại mục lục (`Index Only Scan`) mà không cần đi vào kệ sách lấy cuốn sách thật ra.
   - **Expression Index:** Lập mục lục sẵn theo dạng chữ thường `LOWER(email)` để tìm không phân biệt hoa thường vẫn dùng được Index.
2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `cinema-booking`, em dùng **Partial Index** rất hiệu quả ở 2 bảng nóng: `idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL` và `idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING'` — chỉ đánh index vài chục dòng đang chờ thay vì hàng triệu dòng lịch sử đã xong. **Covering Index** (`CREATE INDEX ... INCLUDE (col)`) nhúng thêm cột để đạt `Index Only Scan` không cần truy cập bảng chính (Heap). Còn **Expression Index** (VD `ON movie (LOWER(title))`) giúp giữ nguyên sức mạnh B-Tree khi query bắt buộc gọi hàm chuyển đổi."*
3. 🔥 **Tech Lead hỏi vặn:** *"Vì sao `Index Only Scan` đôi khi vẫn phải nhảy xuống bảng chính (Heap Fetches > 0) trong PostgreSQL?"*
   → **Đỡ đòn:** *"Vì kiến trúc MVCC của PostgreSQL không lưu thông tin `xmin`/`xmax` trong Index! Để biết dòng đó có hiển thị với transaction hiện tại không, Postgres phải kiểm tra **Visibility Map (VM)** của trang dữ liệu; chỉ những trang đã được `VACUUM` đánh dấu `all-visible` mới bỏ qua được bảng chính. Nếu `autovacuum` chạy chậm, `Heap Fetches` sẽ tăng vọt."*

</details>

#### Câu 18: Kể 6 lý do phổ biến làm mất tác dụng Index trên PostgreSQL, và câu bẫy: Foreign Key có tự động tạo Index không?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Tạo Index xong không có nghĩa câu SQL nào cũng tự dùng nó! Chỉ cần bạn "ngụy trang" cột bằng một hàm (`LOWER(col)`, `DATE(col)`), tìm dấu `%` ở đầu chuỗi, hoặc câu query lấy ra quá nhiều dữ liệu (trên ~20–30% bảng), thì PostgreSQL sẽ bỏ qua Index và chọn đọc thẳng cả bảng (`Seq Scan`) cho đỡ tốn công nhảy qua nhảy lại. Đặc biệt, khác với MySQL InnoDB, PostgreSQL **KHÔNG tự tạo Index cho khóa ngoại (Foreign Key)**!
2. 🎯 **Câu trả lời mẫu 30s:** *"6 nguyên nhân chính khiến Index bị vô hiệu hóa là: **(1) Bọc hàm quanh cột** (`WHERE DATE(start_time) = ...` hoặc `LOWER(title)` trong `MovieRepository.withFilters`); **(2) `LIKE '%keyword%'`** có wildcard ở đầu; **(3) Vi phạm Leftmost Prefix**; **(4) Ép kiểu ngầm** (so sánh `VARCHAR` với số); **(5) Độ chọn lọc thấp / bảng nhỏ** (Planner chủ động chọn `Seq Scan`); **(6) Thống kê `pg_stats` quá cũ**. Và một bẫy cực hay quên: **PostgreSQL KHÔNG tự tạo Index cho Foreign Key** (chỉ tự tạo cho PK và `UNIQUE`), vì vậy trong `cinema-service` tụi em phải chủ động tạo `idx_hall_cinema_id` và `idx_seat_hall_id` để tránh `Seq Scan` khi `JOIN` hoặc `ON DELETE CASCADE`."*
3. 🔥 **Tech Lead hỏi vặn:** *"Trong `ShowtimeService.search()`, làm sao bạn lọc suất chiếu theo `LocalDate` mà không dùng `DATE(start_time) = :date`?"*
   → **Đỡ đòn:** *"Em biến `LocalDate` thành khoảng nửa mở `[fromInclusive, toExclusive)` ở tầng Java (`date.atStartOfDay(VIETNAM_ZONE).toInstant()` tới `date.plusDays(1)...`), rồi viết SQL **`start_time >= :from AND start_time < :to`** — giữ nguyên cột `start_time` trần trụi để ăn trọn B-Tree Index `idx_showtime_start_time`!"*

</details>

#### Câu 19: Khi đọc `EXPLAIN (ANALYZE, BUFFERS)`, bạn nhìn vào những chỉ số nào quan trọng nhất? `loops`, `Buffers` và `external merge Disk` báo hiệu điều gì?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `EXPLAIN` thường chỉ là "dự đoán trên giấy", còn `EXPLAIN (ANALYZE, BUFFERS)` là **chạy thật và bấm giờ từng công đoạn**. Bạn nhìn vào xem Postgres phải lục bao nhiêu trang sách trong RAM (`shared hit`) vs phải chạy ra kho ổ đĩa lấy (`shared read`), vứt đi bao nhiêu dòng thừa (`Rows Removed by Filter`), và cẩn thận một node chạy nhanh `0.5ms` nhưng bị lặp lại **`loops=10000`** → tổng tốn tới **5 giây**!
2. 🎯 **Câu trả lời mẫu 30s:** *"Khi đọc `EXPLAIN (ANALYZE, BUFFERS)`, em soi 5 dấu hiệu cốt lõi: (1) Kiểu Scan (`Index Only Scan` → `Index Scan` → `Bitmap Scan` → cảnh giác `Seq Scan` trên bảng lớn); (2) **Thời gian thực = `actual time × loops`** (đặc biệt trong `Nested Loop`); (3) **`Rows Removed by Filter`** lớn chứng tỏ thiếu Index phù hợp; (4) **`Buffers: shared hit`** (đọc RAM) vs **`shared read`** (đọc đĩa SSD); (5) **`Sort Method: external merge Disk`** báo hiệu vượt ngưỡng `work_mem` khiến Postgres phải đổ dữ liệu ra ổ đĩa để sắp xếp — giải pháp là thêm Index khớp `ORDER BY` (như `idx_booking_user_created (user_id, created_at DESC)`) hoặc cân chỉnh `work_mem`."*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu thấy ước lượng `rows=10` nhưng `actual rows=500000`, chuyện gì đang xảy ra và lệnh nào khắc phục ngay? Ngoài ra, chạy `EXPLAIN ANALYZE` với `DELETE` có lưu ý gì?"*
   → **Đỡ đòn:** *"Chênh lệch hàng nghìn lần giữa `rows` ước lượng và `actual rows` chứng tỏ thống kê `pg_stats` đã lỗi thời khiến Query Planner chọn sai kế hoạch (VD chọn `Nested Loop` thay vì `Hash Join`) — khắc phục ngay bằng lệnh **`ANALYZE tên_bảng;`**. Và vì `EXPLAIN ANALYZE` **thực thi thật câu lệnh**, với `UPDATE`/`DELETE` bắt buộc phải bọc trong **`BEGIN; EXPLAIN (ANALYZE, BUFFERS) DELETE ...; ROLLBACK;`** để không xóa mất dữ liệu thật!"*

</details>

#### Câu 20: Tại sao `OFFSET 100000 LIMIT 20` bị chậm khủng khiếp? Keyset (Cursor) Pagination và `Slice` giải quyết thế nào?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** `OFFSET 100000 LIMIT 20` giống việc bắt thủ thư đếm lần lượt **100.020 cuốn sách** từ đầu giá, xong vứt đi 100.000 cuốn đầu chỉ để đưa cho bạn 20 cuốn cuối! Trang càng sâu thì càng chậm tuyến tính `O(N)`. Trong khi **Keyset (Cursor) Pagination** giống việc kẹp 1 cái bookmark vào cuốn cuối trang trước: lần sau chỉ cần bảo *"lấy cho tôi 20 cuốn đứng ngay sau cuốn có mốc `(created_at, id)` này"* → nhảy thẳng vào vị trí bằng Index trong `O(log n)`!
2. 🎯 **Câu trả lời mẫu 30s:** *"Deep Pagination bằng `OFFSET` chậm vì DB vẫn phải đọc và loại bỏ toàn bộ `OFFSET + LIMIT` dòng trước đó, cộng thêm `Page<T>` của Spring Data luôn bắn thêm câu **`SELECT COUNT(*)`** rất nặng trên bảng lớn (và dễ trượt/lặp dòng nếu có dữ liệu mới chèn vào). Giải pháp là chuyển sang **Keyset (Cursor) Pagination**: `WHERE (created_at, id) < (:lastTime, :lastId) ORDER BY created_at DESC, id DESC LIMIT 20` kết hợp trả về **`Slice<T>`** (lấy `limit + 1` dòng để biết `hasNext`, không cần `COUNT(*)`). Ngoài ra ở tầng API phải chặn DoS bằng cách giới hạn `size` tối đa (như `MovieService` kẹp `size` trong `[1, 100]`)."*
3. 🔥 **Tech Lead hỏi vặn:** *"Keyset Pagination nhanh thế, vậy nhược điểm của nó là gì? Khi nào vẫn phải chấp nhận dùng `OFFSET`?"*
   → **Đỡ đòn:** *"Nhược điểm là **không nhảy thẳng tới trang bất kỳ** (VD bấm thẳng nút Trang 15) và khó đổi chiều sort động nhiều cột. Do đó với Infinite Scroll / nút 'Xem thêm' / lịch sử giao dịch lớn thì dùng Keyset + `Slice`; còn màn hình Admin cần nhảy trang trực tiếp thì dùng `OFFSET` kèm chặn độ sâu trang tối đa hoặc filter theo khoảng ngày."*

</details>

---

### NHÓM E: MVCC, Isolation Levels & Locking (Câu 21 – 25)

#### Câu 21: MVCC trong PostgreSQL hoạt động ra sao (`xmin`, `xmax`)? Tại sao `autovacuum` là "bộ phận sinh tử"?
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** PostgreSQL giống một **cuốn sổ cái không bao giờ dùng tẩy xóa**. Khi giao dịch A sửa dòng ghế từ `PENDING` sang `CONFIRMED`, Postgres không ghi đè lên dòng cũ mà **đánh dấu dòng cũ sắp hết hạn (`xmax`)** rồi viết thêm 1 dòng mới toanh (`xmin`). Nhờ vậy trong lúc A đang sửa mà chưa commit, giao dịch B vào đọc vẫn đọc bản cũ sạch sẽ — **người đọc không bao giờ khóa người ghi, người ghi không bao giờ khóa người đọc**! Tuy nhiên những dòng cũ chết đi (**dead tuples**) sẽ chất đống làm phình bảng, nên cần nhân viên dọn rác nền là **`autovacuum`**.
2. 🎯 **Câu trả lời mẫu 30s:** *"PostgreSQL thực thi MVCC bằng cách gắn các cột hệ thống ẩn **`xmin`** (ID giao dịch tạo dòng) và **`xmax`** (ID giao dịch xóa/cập nhật dòng) vào mỗi tuple ngay trong Heap. Mỗi Transaction nhìn DB qua một Snapshot nên đọc và ghi không block nhau. Nhược điểm là mọi `UPDATE`/`DELETE` đều để lại **dead tuples**, khiến bảng phình to (Table Bloat) và làm chậm quét dữ liệu. **`autovacuum`** chạy nền để: (1) tái sử dụng vùng trống từ dead tuples (khác `VACUUM FULL` khóa toàn bảng); (2) cập nhật Visibility Map cho `Index Only Scan`; (3) đóng băng XID ngăn thảm họa **Transaction ID Wraparound** sau ~2 tỷ giao dịch."*
3. 🔥 **Tech Lead hỏi vặn:** *"Điều gì sẽ xảy ra nếu một giao dịch mở ra (`BEGIN;`) rồi bỏ quên `idle in transaction` suốt 5 tiếng đồng hồ trên Production?"*
   → **Đỡ đòn:** *"`autovacuum` **KHÔNG thể dọn bất kỳ dead tuple nào phát sinh sau thời điểm snapshot của giao dịch đó** vì sợ nó vẫn còn cần đọc! Bảng nóng như `booking` hoặc `outbox_event` sẽ phình to chóng mặt, Index chậm dần và tốn HikariCP Connection. Cách phòng là cấu hình **`idle_in_transaction_session_timeout`** trên PostgreSQL."*

</details>

#### Câu 22: Phân biệt 5 hiện tượng tranh chấp: Dirty Read, Non-Repeatable Read, Phantom Read, **Lost Update** và **Write Skew**!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Dirty Read:** Nhìn trộm nháp bài người khác chưa nộp (họ xé nháp là mình sai).
   - **Non-Repeatable Read:** Đọc 1 dòng 2 lần trong cùng TX thấy giá trị đổi (do người khác vừa `UPDATE` commit).
   - **Phantom Read:** Đếm số dòng 2 lần thấy số lượng thay đổi (do người khác vừa `INSERT`/`DELETE` commit).
   - **Lost Update:** 2 người cùng đọc số dư `100k`, người A cộng `20k` lưu `120k`, người B cộng `30k` lưu đè `130k` → công sức của A **bốc hơi**!
   - **Write Skew:** Khó nhận ra hơn Lost Update vì 2 người **sửa 2 dòng KHÁC NHAU** nhưng cùng phá vỡ 1 quy tắc chung! Ví dụ: quy định bệnh viện *"luôn có ít nhất 1 bác sĩ trực"*, có 2 bác sĩ A và B đang trực; cả 2 cùng đọc thấy `count = 2 >= 2` rồi A tự tắt ca dòng của A, B tự tắt ca dòng của B → kết quả còn **0 bác sĩ trực**!
2. 🎯 **Câu trả lời mẫu 30s:** *"Ngoài 3 hiện tượng đọc cổ điển (Dirty Read, Non-Repeatable Read, Phantom Read), 2 lỗi gây hỏng dữ liệu nghiêm trọng nhất trên Production là **Lost Update** (2 TX cùng đọc-tính-ghi đè lên **cùng 1 dòng**, dễ xảy ra ở `READ COMMITTED`) và **Write Skew** (2 TX cùng đọc chung 1 điều kiện rồi ghi vào **2 dòng khác nhau** làm vi phạm bất biến nghiệp vụ, như 2 admin cùng tạo 2 suất chiếu giao nhau trong 1 phòng ở `ShowtimeService` — vượt qua cả `REPEATABLE READ`!). Chống Lost Update dùng atomic SQL (`SET x = x - 1`), `@Version` hoặc `FOR UPDATE`; chống Write Skew phải dùng **`SERIALIZABLE`**, khóa bản ghi cha (`SELECT ... FOR UPDATE` trên `hall`), hoặc **Exclusion Constraint** trên PostgreSQL."*
3. 🔥 **Tech Lead hỏi vặn:** *"Áp dụng ngay vào `ShowtimeService.create()`: câu check `existsOverlapping(hallId, start, end)` rồi `save(showtime)` có bị Write Skew nếu 2 Admin bấm tạo 2 suất chiếu trùng giờ trong cùng phòng `hall_id = 1` ở cùng mili-giây không?"*
   → **Đỡ đòn:** *"Dạ **CÓ**! Vì 2 transaction insert 2 dòng `showtime` khác nhau nên cả 2 đều thấy `existsOverlapping = false` rồi cùng insert lọt! Để bịt kín ở tầng DB có 2 cách chuẩn: (1) Lock bản ghi cha `SELECT id FROM hall WHERE id = :hallId FOR UPDATE` trước khi check overlap; hoặc (2) dùng **PostgreSQL Exclusion Constraint** (`EXCLUDE USING gist (hall_id WITH =, tstzrange(start_time, end_time) WITH &&)`)."*

</details>

#### Câu 23: So sánh **PostgreSQL** vs **MySQL (InnoDB)** về Isolation Levels, MVCC, Phantom Read và DDL trong Transaction!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Hai "ông lớn" này hay bị phỏng vấn so sánh đối đầu nhất! Nếu ví gọn: **PostgreSQL** mặc định là `READ COMMITTED`, lưu bản cũ ngay trong bảng chính (nhờ `autovacuum` dọn), và ngay cả câu lệnh sửa bảng (`ALTER TABLE`) cũng rollback sạch nếu lỗi. Còn **MySQL InnoDB** mặc định là `REPEATABLE READ`, cất bản cũ ra một ngăn riêng gọi là `Undo Log`, dùng khóa khoảng (`Gap Lock`) để chặn bóng ma, nhưng hễ chạy `ALTER TABLE` là nó tự động ép commit mất tiêu (không rollback được DDL)!
2. 🎯 **Câu trả lời mẫu 30s:** *"Có 4 điểm khác biệt cốt lõi giữa PostgreSQL và MySQL InnoDB: **(1) Isolation mặc định:** Postgres là **`READ COMMITTED`**, MySQL là **`REPEATABLE READ`** (cả hai đều không có Dirty Read trong thực tế); **(2) Cách làm MVCC:** Postgres tạo phiên bản tuple mới ngay trong Heap + dọn bằng `autovacuum`, còn InnoDB ghi đè tại chỗ và đẩy bản cũ vào **Undo Log**; **(3) Chống Phantom Read ở `REPEATABLE READ`:** Postgres dùng Snapshot Isolation (không cần Gap Lock, nếu 2 TX sửa trùng dòng sẽ ném lỗi serialization `40001` yêu cầu retry), còn InnoDB dùng **Next-Key Lock (Record + Gap Lock)** dễ dính deadlock hơn khi insert; **(4) Transactional DDL:** Postgres hỗ trợ **rollback cả `CREATE/ALTER TABLE`** khi Flyway lỗi giữa file, còn MySQL thì tự implicit commit ở mỗi lệnh DDL!"*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu chuyển `@Transactional(isolation = Isolation.REPEATABLE_READ)` trên PostgreSQL, code Spring Boot của bạn bắt buộc phải bổ sung cơ chế gì?"*
   → **Đỡ đòn:** *"Bắt buộc phải có **Retry logic** (VD Spring Retry với backoff ngắn) bắt `CannotAcquireLockException` / SQLState **`40001`** (`could not serialize access due to concurrent update`), vì Postgres sẽ hủy transaction đến sau thay vì chờ đợi như MySQL."*

</details>

#### Câu 24: So sánh Optimistic Locking (`@Version`) vs Pessimistic Locking (`SELECT ... FOR UPDATE`) và 4 cách phòng chống Database Deadlock!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:**
   - **Optimistic Lock (`@Version`):** Tư duy lạc quan kiểu *"chắc chẳng ai tranh đâu"* — cho mọi người mở tài liệu đọc thoải mái không khóa cửa, nhưng kẹp 1 số phiên bản (`version = 1`). Ai lưu trước nâng lên `version = 2`; người lưu sau kèm điều kiện `WHERE version = 1` thấy sửa được `0` dòng là biết có người nhanh tay hơn rồi → báo lỗi xung đột!
   - **Pessimistic Lock (`FOR UPDATE`):** Tư duy cẩn trọng kiểu *"khóa trái cửa phòng vệ sinh ngay lúc bước vào"* — ai đến sau phải đứng ngoài xếp hàng chờ tới khi bạn commit mở cửa.
2. 🎯 **Câu trả lời mẫu 30s:** *"**Optimistic Locking (`@Version`)** không giữ DB lock lúc đọc, sinh câu `UPDATE ... SET version = version + 1 WHERE id = ? AND version = ?`, rất hợp khi đọc nhiều và ít xung đột (trong `cinema-booking`, `Booking` và `Payment` dùng `@Version` để chặn job hết hạn đụng độ với webhook thanh toán). **Pessimistic Locking (`SELECT ... FOR UPDATE`)** khóa cứng dòng ngay khi đọc, hợp nơi xung đột cực cao (như trừ tồn kho/số dư ví) nhưng dễ nghẽn hàng chờ và gây **Deadlock** (TX1 giữ A chờ B, TX2 giữ B chờ A). 4 quy tắc chống Deadlock: **(1) Luôn khóa tài nguyên theo thứ tự cố định** (VD sort danh sách mã ghế `A1 → A2` trước khi khóa); **(2) Giữ Transaction cực ngắn**; **(3) Đặt `lock_timeout`**; **(4) Có cơ chế retry** khi PostgreSQL deadlock detector hủy 1 bên (SQLState `40P01`)."*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu 1.000 người cùng lao vào tranh đúng 1 chiếc ghế VIP lúc mở bán flash sale, nên dùng `@Version` hay `FOR UPDATE`?"*
   → **Đỡ đòn:** *"Cả hai đều **không tối ưu làm tuyến đầu** khi 1.000 request đập thẳng DB: `@Version` sẽ khiến 999 request đọc thừa rồi rollback/retry nát DB, còn `FOR UPDATE` làm 999 request xếp hàng giữ cạn HikariCP Pool! Giải pháp đúng như `cinema-booking` là đưa **Redis Lua Atomic Lock** ra tuyến đầu chặn 999 người ngay trên RAM trong dưới 1ms, chỉ cho đúng 1 người thắng đi xuống DB."*

</details>

#### Câu 25: Giải thích cơ chế `SELECT ... FOR UPDATE SKIP LOCKED` trong `OutboxRelay` và kiến trúc **3 lớp phòng thủ chống bán trùng ghế** của `cinema-booking`!
<details>
<summary>💡 Mở đáp án 3 tầng</summary>

1. 🎈 **Hiểu bản chất:** Tưởng tượng 3 nhân viên thu ngân (`3 Pod`) cùng đứng trước khay 300 tờ hóa đơn chưa gửi (`outbox_event`). Nếu dùng `FOR UPDATE` thường, nhân viên 1 cầm 100 tờ đầu thì 2 nhân viên kia phải **đứng khoanh tay nhìn**! Còn với **`FOR UPDATE SKIP LOCKED`**, nhân viên 2 thấy 100 tờ đầu đang có tay người khác giữ thì **nhảy cóc bỏ qua**, nhặt ngay tờ `101..200`, nhân viên 3 nhặt ngay `201..300` — vừa làm song song gấp 3 tốc độ, vừa không bao giờ 2 người gửi trùng 1 tờ!
2. 🎯 **Câu trả lời mẫu 30s:** *"Trong `common-lib/OutboxRelay`, câu SQL `SELECT ... FROM outbox_event WHERE published_at IS NULL ORDER BY created_at LIMIT 100 FOR UPDATE SKIP LOCKED` kết hợp Partial Index `idx_outbox_unpublished` cho phép nhiều replica xử lý song song các lô sự kiện mà không block nhau và không trùng lặp. Còn để chống bán trùng ghế tuyệt đối, `cinema-booking` dựng **3 lớp phòng thủ (Defense in Depth)**: **(1) Lớp 1 — Redis Lua (`hold_seats.lua`)** giữ ghế nguyên tử trên single-thread Redis (TTL 10 phút) cản 99% xung đột trước khi chạm DB; **(2) Lớp 2 — JPA `@Version` Optimistic Lock** trên bảng `booking` ngăn chuyển trạng thái tranh chấp giữa thanh toán và job hết hạn; **(3) Lớp 3 — `UNIQUE (showtime_id, seat_code)` trên bảng `sold_seat`** làm chốt chặn cuối cùng bất khả xâm phạm ở tầng PostgreSQL (kể cả khi Redis bị mất dữ liệu)."*
3. 🔥 **Tech Lead hỏi vặn:** *"Nếu Redis bị restart đột ngột mất sạch key giữ ghế, liệu lớp 3 (`sold_seat` UNIQUE) có cứu được không và `booking-service` xử lý trạng thái Redis rỗng thế nào?"*
   → **Đỡ đòn:** *"Chắc chắn không bao giờ bán trùng ghế đã thanh toán vì khi xác nhận đơn (`BookingSagaTxService.confirmOrRequestRefund`), hệ thống chèn `sold_seat` trước — đơn đến sau đụng `DataIntegrityViolationException` sẽ thất bại và không được confirm (hoặc chuyển sang luồng hoàn tiền `RefundRequested`). Ngoài ra `SeatHoldStore` còn có cơ chế rebuild lại tập `seat:sold:{showtimeId}` từ DB khi Redis cache miss."*

</details>

---

## CHƯƠNG 4: 4 Case Study Tình Huống "Đời Thực Production" (Vòng Phỏng Vấn Sâu)

> Đây là dạng câu hỏi **"tình huống mở"** quyết định mức lương Mid/2 năm KN. Đừng nhảy thẳng vào giải pháp — hãy trả lời theo mạch **Khoanh vùng bằng số liệu → Chẩn đoán nguyên nhân gốc → Giải pháp an toàn → Đo lại kiểm chứng**.

---

### Case 1: Tối thứ 7 cao điểm, API lịch sử đặt vé (`GET /api/bookings/me?page=0&size=20`) bỗng chậm từ 40ms lên 5 giây! Bạn xử lý thế nào?
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

1. **Bước 1 — Khoanh vùng nút cổ chai (Không đoán mò!):**
   - Mở **Grafana Tempo (Distributed Tracing)** xem 5 giây đang nằm ở đoạn nào: API Gateway, JWT verify, Java GC Stop-The-World, HikariCP chờ Connection, hay câu SQL PostgreSQL?
   - Kiểm tra đồng thời dashboard **HikariCP Active/Pending** và **PostgreSQL CPU/I/O**.
2. **Bước 2 — Bắt tận tay thủ phạm SQL & Hibernate:**
   - Truy vấn `pg_stat_statements` (xếp theo `total_exec_time` / `mean_exec_time`) và kiểm tra `pg_stat_activity` xem có câu nào đang `wait_event_type = 'Lock'` không.
   - Kiểm tra 2 bệnh kinh điển trên JPA:
     - **Bệnh N+1:** Có phải lấy 20 `Booking` rồi Hibernate bắn thêm 20 câu `SELECT * FROM booking_seat WHERE booking_id = ?` không? (Sửa bằng query 2 bước theo ID + `JOIN FETCH` hoặc `@BatchSize`).
     - **Bệnh `HHH90003004` / Deep `OFFSET`:** Có ai gửi `page=5000` hoặc `JOIN FETCH` chung với `Pageable` kéo cả bảng lên RAM không?
3. **Bước 3 — Chạy `EXPLAIN (ANALYZE, BUFFERS)` trên câu SQL chậm nhất:**
   - Soi xem câu `WHERE user_id = ? ORDER BY created_at DESC LIMIT 20` có đang bị `Seq Scan` hay `Sort Method: external merge Disk` không?
   - Kiểm chứng lại Index **`idx_booking_user_created ON booking (user_id, created_at DESC)`**: nếu có rồi mà vẫn không ăn → kiểm tra xem có ép kiểu ngầm, có thiếu cột filter (`status`), hay bảng mới phình lớn mà thống kê `pg_stats` cũ (chạy `ANALYZE booking;`).
4. **Bước 4 — Vá an toàn & Chứng minh bằng số liệu:**
   - Thêm/sửa Index bằng `CREATE INDEX CONCURRENTLY`, đổi sang **Keyset Pagination + `Slice`** (bỏ câu `SELECT COUNT(*)` thừa), dùng **DTO Projection** chỉ lấy cột cần thiết.
   - Đo lại bằng `EXPLAIN (ANALYZE, BUFFERS)` (so `Execution Time` & `Buffers`) và test tải bằng k6 để chứng minh p95 quay về `< 50ms`.

</details>

---

### Case 2: Bảng `booking` đang có 10 triệu dòng và nhận 500 req/s liên tục. Sếp yêu cầu: (a) Đổi tên cột `phone` → `phone_number`, (b) Thêm Index cho `(showtime_id, status)`. KHÔNG được tắt server!
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

**Bài toán (a) — Đổi tên cột Zero-Downtime bằng Expand-and-Contract:**
- ❌ **Cấm tuyệt đối:** `ALTER TABLE booking RENAME COLUMN phone TO phone_number;` — sẽ làm toàn bộ Pod đang chạy bản code cũ lập tức lỗi `column "phone" does not exist` trong lúc Rolling Update!
- ✅ **4 pha chuẩn công nghiệp:**
  1. **Pha 1 (Expand — Flyway `V3`):** `ALTER TABLE booking ADD COLUMN phone_number VARCHAR(20);` *(Lưu ý: trên PostgreSQL 11+, thêm cột `NULLABLE` hoặc có `DEFAULT` hằng số chỉ sửa metadata trong tích tắc, không rewrite cả bảng — nhưng vẫn nhớ đặt `SET lock_timeout = '2s';` để nếu có TX dài đang giữ lock thì fail nhanh, không tạo hàng đợi lock làm treo traffic!).*
  2. **Pha 2 (Dual-Write & Backfill):** Deploy app bản mới ghi song song cả `phone` và `phone_number`, đọc ưu tiên `COALESCE(phone_number, phone)`. Chạy job/script backfill dữ liệu 10 triệu dòng theo từng batch 2.000 dòng (có `sleep` nhẹ để `autovacuum` kịp thở).
  3. **Pha 3 (Switch Read & Stop Old Write):** Khi backfill đạt 100% và mọi Pod đã lên bản mới, deploy bản tiếp theo chỉ đọc/ghi `phone_number` (có thể thêm `NOT NULL` an toàn bằng trick `ADD CONSTRAINT ... CHECK (phone_number IS NOT NULL) NOT VALID` rồi `VALIDATE CONSTRAINT` để không giữ `ACCESS EXCLUSIVE` lock suốt quá trình quét 10 triệu dòng!).
  4. **Pha 4 (Contract — Flyway `V4`):** Sau khi theo dõi ổn định, xóa cột `phone` cũ.

**Bài toán (b) — Thêm Index không khóa bảng trên 10 triệu dòng:**
- ❌ **Cấm tuyệt đối:** `CREATE INDEX idx_booking_showtime_status ON booking (showtime_id, status);` — lệnh thường giữ `SHARE` lock, chặn đứng mọi `INSERT/UPDATE/DELETE` trong suốt vài phút dựng Index → sập tính năng đặt vé!
- ✅ **Cách làm chuẩn:** Dùng **`CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_booking_showtime_status ON booking (showtime_id, status);`**.
- 🔥 **Cú chốt điểm Senior với Flyway:** PostgreSQL **KHÔNG cho phép** chạy `CREATE INDEX CONCURRENTLY` bên trong một Transaction block (`BEGIN ... COMMIT`), mà mặc định Flyway lại bọc mỗi file `.sql` trong 1 Transaction! Vì vậy bắt buộc tạo file cấu hình đi kèm `V5__add_idx_booking.sql.conf` chứa `executeInTransaction=false` (hoặc tách riêng file không transaction). Nếu lệnh bị gián đoạn tạo ra Index ở trạng thái `INVALID`, phải `DROP INDEX CONCURRENTLY` rồi tạo lại.

</details>

---

### Case 3: Đúng giây thứ 600 (hết hạn giữ vé 10 phút), `BookingExpiryJob` và Webhook thanh toán thành công (`PaymentSucceeded`) cùng chạm vào đúng 1 đơn `booking`! Chuyện gì xảy ra trong `cinema-booking`?
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

Đây là kịch bản **Race Condition kinh điển của hệ thống bán vé**, và `cinema-booking` xử lý gọn ghẽ theo 2 nhánh tùy ai **commit xuống PostgreSQL trước đúng 1 mili-giây** nhờ **`@Version` Optimistic Locking** + **Saga Compensation**:

- **Chuẩn bị trước khi đụng độ:**
  - Cả `BookingExpiryService.expireSingleBooking()` và `BookingSagaTxService.confirmOrRequestRefund()` đều chạy trong `@Transactional`, tải cùng bản ghi `Booking(status = PENDING, version = 0)`.
  - Lưu ý: `BookingExpiryJob` còn có **ShedLock** đảm bảo không có 2 pod job hết hạn tự đánh nhau.

- **Nhánh 1 — Webhook Thanh toán thắng (`confirmOrRequestRefund` commit trước):**
  1. Luồng Thanh toán kiểm tra `inboxGuard.markProcessed(eventId)`, chèn `sold_seat` (chốt `UNIQUE`), đổi `status = CONFIRMED`, gọi `saveAndFlush()` → SQL `UPDATE booking SET status = 'CONFIRMED', version = 1 WHERE id = ? AND version = 0` thành công (`1 row updated`), ghi `BookingConfirmed` vào `outbox_event` và **COMMIT**.
  2. Vài mili-giây sau, `BookingExpiryService` gọi `saveAndFlush()` với `WHERE id = ? AND version = 0` → **`0 rows updated`** → Hibernate ném **`OptimisticLockException`**!
  3. Transaction của Job hết hạn **ROLLBACK sạch sẽ** — nhờ dùng `TransactionSynchronization.afterCommit()`, đoạn code nhả ghế Redis và bắn WebSocket `AVAILABLE` **KHÔNG BAO GIỜ chạy**! Khách vẫn nhận được vé + mã QR an toàn.

- **Nhánh 2 — Job Hết hạn thắng (`expireSingleBooking` commit trước):**
  1. Job hết hạn đổi `status = EXPIRED, version = 1`, ghi `BookingExpired` vào outbox, **COMMIT**, rồi `afterCommit()` mới nhả ghế trên Redis cho người khác mua.
  2. Luồng Thanh toán đến sau (hoặc gặp `OptimisticLockException` rồi Kafka retry đọc lại `Booking` mới) thấy `booking.getStatus() == BookingStatus.EXPIRED`!
  3. Thay vì chèn `sold_seat` (rất nguy hiểm vì ghế có thể đã bị người thứ 2 giữ rồi!), `BookingSagaTxService` đi vào nhánh **Saga Compensation**: ghi ngay sự kiện **`RefundRequested`** vào `outbox_event` → `payment-service` tự động hoàn tiền lại cho khách và `notification-service` gửi mail xin lỗi!
- **Kết luận ghi điểm:** **Không bao giờ mất tiền khách, không bao giờ bán trùng ghế, không bao giờ lệch Redis với PostgreSQL!**

</details>

---

### Case 4: Production tự nhiên báo `HikariPool-1 - Connection is not available, request timed out after 30000ms`! Liệt kê 5 nguyên nhân hay gặp nhất & cách khoanh vùng trong 5 phút!
<details>
<summary>🔍 Mở phân tích từng bước chuẩn Tech Lead</summary>

Thông báo này có nghĩa là **tất cả Connection trong Pool (VD 10/10) đều đang bị chiếm cứng**, request mới phải đứng đợi quá `30 giây` mà không mượn được cái nào. Đừng vội tăng `maximum-pool-size` lên 200 (sẽ giết chết PostgreSQL vì tốn RAM/context-switch)! Hãy khoanh vùng theo **5 nghi phạm hàng đầu**:

1. **Nghi phạm #1 — Gọi mạng / tác vụ chậm bên trong `@Transactional` (Hay gặp nhất!):**
   - Ví dụ gọi HTTP/Feign/gRPC/Elasticsearch/Email bên trong `@Transactional` khi dịch vụ đối tác đang chậm 15 giây → 10 request đồng thời là chiếm hết 10 Connection.
2. **Nghi phạm #2 — Bật `spring.jpa.open-in-view: true` (OSIV):**
   - Connection bị giữ suốt quá trình render JSON hoặc gọi thêm dịch vụ phụ ở tầng Controller.
3. **Nghi phạm #3 — SQL chậm / Lock Contention / `idle in transaction` trên PostgreSQL:**
   - 1 câu query thiếu Index chạy 20 giây, hoặc 1 transaction quên commit đang giữ Row Lock / Table Lock làm hàng loạt transaction khác đứng chờ lock trong khi vẫn ôm Connection HikariCP.
4. **Nghi phạm #4 — `Propagation.REQUIRES_NEW` gây Pool Starvation Deadlock:**
   - 10 thread đều đang giữ Connection 1 (TX cha) và đồng loạt chờ Connection 2 (`REQUIRES_NEW`) → đứng hình cả cụm đúng 30s rồi đồng loạt timeout!
5. **Nghi phạm #5 — Rò rỉ Connection (Connection Leak) hoặc Virtual Threads Pinning:**
   - Dùng JDBC thuần (`DataSource.getConnection()`) mà quên đóng trong `try-with-resources`, hoặc dùng `synchronized` bọc quanh I/O trên Java 21 Virtual Threads gây nghẽn carrier threads.

**Quy trình khoanh vùng thần tốc trong 5 phút:**
1. **Bật/xem Hikari metrics trên Grafana:** `hikaricp_connections_active` (đang full 10/10?) và `hikaricp_connections_pending` (bao nhiêu request đang xếp hàng?).
2. **Bật `leak-detection-threshold: 5000` (5s)** trên HikariCP → log sẽ in thẳng **stack trace đúng dòng code Java nào đang giữ Connection quá 5 giây**!
3. **Chạy 1 câu SQL vàng trên PostgreSQL** để xem 10 Connection đó đang làm gì:
   ```sql
   SELECT pid, state, wait_event_type, wait_event,
          now() - xact_start AS tx_duration, left(query, 120)
     FROM pg_stat_activity
    WHERE datname = current_database() AND state <> 'idle'
    ORDER BY tx_duration DESC;
   ```
   - Nếu thấy `state = 'active'` lâu → SQL chậm hoặc đang đợi Lock (`wait_event_type = 'Lock'`).
   - Nếu thấy `state = 'idle in transaction'` lâu → ứng dụng Java đang bận làm việc ngoài DB (gọi mạng, OSIV, `REQUIRES_NEW` deadlock, hoặc leak) trong khi vẫn ôm Transaction!

</details>

---

## CHƯƠNG 5: Thang Chấm Điểm Tự Đánh Giá & Tiêu Chí Mở Khóa Tuần 3

Hãy tự chấm điểm thật trung thực sau khi hoàn thành trọn bộ **25 câu hỏi + 4 Case Study** (mỗi câu đúng bản chất + nêu được ví dụ `cinema-booking` = **1 điểm**; mỗi Case Study giải thích đủ mạch lạc = **2,5 điểm**; tổng **35 điểm**):

| Mức điểm | Đánh giá năng lực hiện tại | Hành động tiếp theo |
|---|---|---|
| **30 – 35 điểm** 🏆 | **Chuẩn phỏng vấn Backend 2 năm KN!** Hiểu bản chất sâu, biết đọc `EXPLAIN`, tránh bẫy `@Transactional` & MVCC. | Chúc mừng bạn! **Mở khóa ngay Tuần 3 (Redis Caching & Elasticsearch)**! |
| **22 – 29 điểm** ✅ | **Nền tảng khá vững (Junior+ / sắp chạm Mid).** Còn lấn cấn vài câu sâu như `Write Skew`, `REQUIRES_NEW` deadlock hoặc `EXPLAIN Buffers`. | Đánh dấu lại 5–7 câu bị vấp, ôn kỹ lại trong 30 phút ngày mai rồi sang Tuần 3. |
| **14 – 21 điểm** 🟡 | **Hiểu lờ mờ, dễ bị vặn ở vòng Follow-up.** Có thể biết định nghĩa nhưng chưa gắn mượt vào luồng thực tế. | Đọc lại đúng phần bị yếu trong `DAY_02_PART1..3`, `DAY_09`, `DAY_10` rồi mock lại nhóm đó. |
| **< 14 điểm** 🔴 | **Chưa sẵn sàng đi phỏng vấn phần DB.** Đừng nóng vội chạy sang Tuần 3! | Dành thêm 2 buổi xem lại sơ đồ Chương 1 và tập nói to lại từng nhóm 5 câu/ngày. |

### Checklist 6 Tiêu Chí "Mở Khóa Tuần 3 (Redis Caching & Elasticsearch)"
Tick đủ ít nhất **5/6 ô** dưới đây là bạn đã hoàn toàn đủ nội lực để chinh phục **Ngày 15–21**:

- [ ] **Tiêu chí 1 (Schema & Flyway):** Giải thích trơn tru `ddl-auto: validate`, `checksum`, Expand-and-Contract, `CREATE INDEX CONCURRENTLY`, `BIGSERIAL` vs `UUID`, `BigDecimal` & `TIMESTAMPTZ`.
- [ ] **Tiêu chí 2 (JPA & REST):** Phân biệt rành mạch Persistence Context / Dirty Checking / `flush` vs `commit`, 4 cách diệt N+1 (kèm bẫy `HHH90003004`), tắt OSIV, `@NotBlank` vs `@NotEmpty` và `VIA_DTO`.
- [ ] **Tiêu chí 3 (`@Transactional`):** Nhận diện ngay Self-Invocation, Checked Exception không rollback, `UnexpectedRollbackException`, `REQUIRES_NEW` Pool Deadlock, và biết dùng `AFTER_COMMIT`.
- [ ] **Tiêu chí 4 (Index & `EXPLAIN`):** Thuộc lòng Leftmost Prefix, Partial/Covering Index, FK không tự có Index, đọc được `actual time × loops`, `Buffers`, `external merge Disk` và Keyset Pagination.
- [ ] **Tiêu chí 5 (MVCC & Locking):** Phân biệt được Postgres vs MySQL InnoDB, Lost Update vs Write Skew, `@Version` vs `FOR UPDATE` vs `FOR UPDATE SKIP LOCKED`, và vẽ lại được **3 lớp chống bán trùng ghế**.
- [ ] **Tiêu chí 6 (Phản xạ Production):** Tự tin trình bày mạch lạc quy trình điều tra khi API chậm 5 giây hoặc cạn HikariCP Pool mà không đoán mò.

> 🚀 **Gợi ý bước tiếp theo (Ngày 15 — Tuần 3):** Bạn đã hiểu vì sao mọi truy vấn đập thẳng xuống PostgreSQL đều có giới hạn — đặc biệt khi tìm kiếm text `LIKE '%...%'` (`MovieRepository.searchByKeyword`) và tải danh sách phim lặp đi lặp lại. Tuần 3 sẽ mở khóa **Redis Caching** (3 lỗi kinh điển: Avalanche / Penetration / Stampede) và **Elasticsearch** (Inverted Index + `AFTER_COMMIT` sync + Fallback) ngay trên `movie-service`!
