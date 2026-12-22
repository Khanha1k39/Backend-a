# NGÀY 12 — Giải Phẫu Sâu `cinema-service`: `BigDecimal`, Chống Trùng Lịch Chiếu, Múi Giờ Quốc Tế, JPA `Specification` & Idempotent Seeder

> **Thời lượng đọc & nghiền ngẫm:** Trọn **1 ngày (5 – 7 tiếng)** — chia làm 4 block (~1.5 tiếng/block).
> **Triết lý của tài liệu này (Zero-to-Hero):** Dù bạn mới bắt đầu từ **con số 0 về Backend** (chưa từng nghe `BigDecimal`, `Specification`, `Instant`, `Race Condition` hay `PATCH` là gì), mọi khái niệm đều được giải thích bằng **ví dụ đời thường trước**, rồi mới mổ xẻ **từng dòng code thật** trong `cinema-service`, và cuối cùng đẩy lên **góc độ phỏng vấn Backend Spring Boot 2 năm kinh nghiệm**.
>
> **Các file thật trong repo nên mở song song khi đọc:**
> - Schema & Seed: `cinema-service/src/main/resources/db/migration/V1__init.sql` & `V2__seed.sql`
> - Domain: `Cinema.java`, `Hall.java`, `Seat.java`, `SeatType.java`, `Showtime.java`
> - Persistence: `CinemaRepository.java`, `HallRepository.java`, `SeatRepository.java`, `ShowtimeRepository.java`
> - Application: `CinemaService.java`, `ShowtimeService.java`, `ShowtimeSeeder.java`
> - API & gRPC: `CinemaController.java`, `ShowtimeController.java`, `CreateShowtimeRequest.java`, `ShowtimeDto.java`, `ShowtimeDetailDto.java`, `SeatPriceDto.java`, `ShowtimeGrpcEndpoint.java`
> - Unit Test: `cinema-service/src/test/java/com/cinema/cinema/application/SeatPricingAndShowtimeServiceTest.java`

---

## Lịch học gợi ý trong ngày
- **Block 1 (1.5 tiếng):** Chương 1 & Chương 2 — Bức tranh toàn cảnh `cinema-service`, 4 bảng DB & bài toán tính tiền vé bằng `BigDecimal` + `SeatType`.
- **Block 2 (1.5 tiếng):** Chương 3 — Thuật toán chống trùng lịch chiếu (`Overlap Detection`) & bài toán Race Condition ở tầng PostgreSQL (`EXCLUDE USING gist`).
- **Block 3 (1.5 tiếng):** Chương 4 & Chương 5 — Ngày giờ chuẩn quốc tế (`Instant` vs `LocalDate` vs `ZonedDateTime`) & lọc động với JPA `Specification` chống N+1.
- **Block 4 (1.5 tiếng):** Chương 6 & Chương 7 — `ShowtimeSeeder` (`ApplicationRunner`), REST `PATCH` vs `PUT`, 3 bài tập tự suy luận & 10 câu hỏi phỏng vấn chốt Ngày 12.

---

# CHƯƠNG 1: Bức Tranh Tổng Thể `cinema-service` (Nhìn 1 Hình Hiểu Cả Service)

## 1.1 `cinema-service` đóng vai trò gì trong cả hệ thống rạp chiếu phim?

Hãy tưởng tượng một chuỗi rạp chiếu phim ngoài đời thật có 3 phòng ban tách biệt:
1. **`movie-service` (Kho phim):** Chỉ giữ danh mục phim — phim tên gì, dài bao nhiêu phút, diễn viên nào, poster ra sao. Nó không quan tâm rạp có mấy phòng hay ghế số mấy.
2. **`cinema-service` (Quản lý tòa nhà rạp & bảng lịch chiếu):** Nắm trong tay danh sách cụm rạp (Hà Nội, TP.HCM), từng phòng chiếu, sơ đồ 75 ghế ngồi của mỗi phòng, và **bảng lịch chiếu** (phim nào chiếu ở phòng nào, mấy giờ, giá vé bao nhiêu, có phải suất HOT không).
3. **`booking-service` (Quầy bán vé):** Chuyên giữ ghế, tạo đơn đặt vé, thu tiền. Mỗi lần khách bấm vào chọn ghế, quầy vé cần hỏi `cinema-service`: *"Suất #42 chiếu phòng nào, danh sách ghế và giá tiền từng ghế là bao nhiêu?"*

Điểm cực kỳ thú vị của `cinema-service` là nó mở **2 cánh cửa giao tiếp cùng lúc** (Dual Entrypoints), nhưng cả hai đều đi qua chung một bộ não `ShowtimeService`:

```text
         Khách hàng / Admin (Web, Mobile)                    booking-service (Nội bộ siêu tốc)
                       │                                                     │
            HTTP REST (JSON) :8082                                 gRPC (Protobuf) :9090
                       ▼                                                     ▼
      ┌──────────────────────────────────┐                  ┌──────────────────────────────────┐
      │ CinemaController                 │                  │ ShowtimeGrpcEndpoint             │
      │  GET /api/cinemas                │                  │  rpc GetShowtime(showtimeId)     │
      │  GET /api/cinemas/{id}/halls     │                  │  -> trả thông tin suất + 75 ghế  │
      │ ShowtimeController               │                  │     & giá vé dạng chuỗi chính xác│
      │  GET   /api/showtimes?movieId=.. │                  └────────────────┬─────────────────┘
      │  GET   /api/showtimes/{id}       │                                   │
      │  POST  /api/showtimes   [ADMIN]  │                                   │
      │  PATCH /api/showtimes/{id}/hot   │                                   │
      └────────────────┬─────────────────┘                                   │
                       │                                                     │
                       └──────────────────────┐   ┌──────────────────────────┘
                                              ▼   ▼
                      ┌────────────────────────────────────────────────┐
                      │   Application Layer: CinemaService             │
                      │                      ShowtimeService           │
                      │                      ShowtimeSeeder (Startup)  │
                      └───────────┬───────────────────────┬────────────┘
                                  │                       │ OpenFeign + CircuitBreaker
                                  ▼                       ▼
                    PostgreSQL (cinema_db)         movie-service (:8081)
                   [cinema, hall, seat, showtime]  (chỉ gọi khi Admin tạo suất mới)
```

> **Ghi chú người mới:** Tại sao phải có thêm cửa **gRPC `:9090`** bên cạnh **HTTP REST `:8082`**?
> - **HTTP REST** gửi dữ liệu dạng chữ JSON (dễ đọc bằng mắt người, trình duyệt gọi trực tiếp được) → lý tưởng cho người dùng và Admin.
> - **gRPC** gửi dữ liệu dạng nhị phân nén chặt (Protobuf) qua HTTP/2 → nhanh hơn và tốn ít băng thông hơn nhiều khi các microservice nói chuyện với nhau hàng nghìn lần mỗi giây.
> - Nhìn vào `ShowtimeGrpcEndpoint.java` (dòng 32): nó gọi lại y nguyên `showtimeService.getShowtimeDetail(request.getShowtimeId())`! Nguyên tắc vàng: **nghiệp vụ nằm 1 chỗ duy nhất ở Service, Controller (REST) và gRPC Endpoint chỉ là "phiên dịch viên" đổi đầu vào/đầu ra.**

---

## 1.2 Sơ đồ 4 bảng dữ liệu & Quan hệ Entity trong `cinema_db`

Trong cơ sở dữ liệu quan hệ (SQL), **quan hệ 1-Nhiều (`1 → N`)** giống như một cuốn sổ hộ khẩu: **1 Rạp (`Cinema`) có nhiều Phòng (`Hall`)**, **1 Phòng (`Hall`) có nhiều Ghế (`Seat`)** và chiếu **nhiều Suất chiếu (`Showtime`)**. Bảng ở phía "Nhiều" sẽ cầm một cột mã trỏ ngược về bảng phía "Một" — gọi là **Khóa ngoại (Foreign Key)**.

```text
┌─────────────────────┐
│       cinema        │  (2 rạp: CGV Vincom Bà Triệu, CGV Landmark 81)
│ PK id               │
│    name, address    │
│    city             │
└──────────┬──────────┘
           │ 1 : N  (hall.cinema_id -> cinema.id, ON DELETE CASCADE)
           ▼
┌─────────────────────┐
│        hall         │  (4 phòng: mỗi rạp 2 phòng — IMAX & 2D, 8 hàng x 10 cột)
│ PK id               │  UNIQUE(cinema_id, name)
│ FK cinema_id        │
│    name, rows, cols │
└─────┬──────────┬────┘
      │          │
      │ 1 : N    │ 1 : N  (showtime.hall_id -> hall.id, ON DELETE RESTRICT !!)
      │ CASCADE  │
      ▼          ▼
┌───────────┐  ┌──────────────────────────────────────────────────────────┐
│   seat    │  │                         showtime                         │
│ PK id     │  │ PK id                                                    │
│ FK hall_id│  │    movie_id     (KHÔNG CÓ FK sang bảng movie!)           │
│ code (A1) │  │    movie_title  (Lưu dư - Denormalized)                  │
│ row_label │  │    poster_url   (Lưu dư - Denormalized)                  │
│ seat_num  │  │ FK hall_id                                               │
│ seat_type │  │    start_time   TIMESTAMPTZ                              │
└───────────┘  │    end_time     TIMESTAMPTZ                              │
(75 ghế/phòng  │    base_price   NUMERIC(12, 0)                           │
 = 300 ghế)    │    hot          BOOLEAN                                  │
               │    created_at   TIMESTAMPTZ                              │
               └──────────────────────────────────────────────────────────┘
```

### Ba chi tiết thiết kế "nhỏ mà có võ" trong `V1__init.sql` và Domain Entities:

1. **Tại sao `hall`/`seat` dùng `ON DELETE CASCADE`, còn `showtime` lại dùng `ON DELETE RESTRICT`?**
   - Trong `V1__init.sql`:
     - Dòng 10 & 19: xóa 1 rạp thì xóa luôn phòng (`CASCADE`); xóa 1 phòng thì xóa luôn 75 cái ghế cố định gắn trên sàn phòng đó (`CASCADE`).
     - Dòng 32: `hall_id BIGINT NOT NULL REFERENCES hall(id) ON DELETE RESTRICT` — nếu phòng đó **đã có lịch chiếu** (khách có thể đã mua vé!), PostgreSQL sẽ **cấm tuyệt đối** không cho xóa phòng để tránh bay mất lịch sử suất chiếu!
2. **Tại sao trong `Hall.java`, `Seat.java`, `Showtime.java` luôn viết `@ManyToOne(fetch = FetchType.LAZY, optional = false)`?**
   - Trong JPA/Hibernate, mặc định của `@ManyToOne` là **`EAGER`** (tải ngay lập tức). Nếu không ghi rõ `FetchType.LAZY`, mỗi khi bạn tải 1 `Seat`, Hibernate tự động lôi cổ thêm `Hall`, rồi lôi cổ tiếp `Cinema` dù bạn không cần dùng tới!
   - Ghi `FetchType.LAZY` nghĩa là: *"Lúc nào code tôi thực sự gọi `showtime.getHall()` thì hãy tải, đừng tự ý kéo theo!"* (Và khi nào cần dùng thì ta chủ động dùng `JOIN FETCH` như ở Chương 5).
3. **Seed dữ liệu phòng & ghế (`V2__seed.sql`):**
   - Mỗi phòng có **75 ghế**: Hàng `A, B, C` (3 × 10 = 30 ghế `STANDARD`), Hàng `D, E, F, G` (4 × 10 = 40 ghế `VIP`), Hàng `H` (5 ghế `COUPLE` đôi rộng gấp đôi nên 1 hàng chỉ xếp 5 ghế).
   - 3 dòng cuối của `V2__seed.sql` (`SELECT setval(pg_get_serial_sequence(...))`) là mẹo PostgreSQL cực quan trọng: vì ta tự chèn ID cứng `1, 2, 3, 4` cho `cinema` và `hall`, bộ đếm tự tăng (`BIGSERIAL`) của Postgres vẫn đang đứng ở `1`. Nếu không cập nhật `setval`, lần `INSERT` tiếp theo từ app sẽ bị nổ lỗi **Duplicate Primary Key**!

---

## 1.3 Tại sao bảng `showtime` KHÔNG có khóa ngoại trỏ sang `movie`?

Người mới học SQL thường thắc mắc ngay: *"Sao `hall_id` có `REFERENCES hall(id)`, còn `movie_id` lại chỉ là `BIGINT NOT NULL` trơ trọi, thậm chí còn chép cả `movie_title` và `poster_url` sang bảng `showtime` cho tốn bộ nhớ?"*

Đây là **2 nguyên lý nền tảng nhất của kiến trúc Microservices**:

1. **Database-per-Service (Mỗi service một database riêng):**
   - `movie-service` sở hữu database `movie_db`. `cinema-service` sở hữu database `cinema_db`.
   - PostgreSQL **không thể tạo Foreign Key xuyên qua hai database khác nhau** (và ngay cả dùng chung server DB, ta cũng cấm nối FK chéo để hai service có thể nâng cấp, scale hoặc tách sang máy chủ vật lý riêng biệt mà không chết chùm).
   - Vì không có FK ở tầng DB, ta kiểm tra tính hợp lệ của `movie_id` ở tầng ứng dụng: khi Admin tạo suất chiếu mới (`ShowtimeService.create`), `cinema-service` gọi sang `movie-service` qua `MovieCatalogGateway` để hỏi xem phim đó có thật không và dài bao nhiêu phút.
2. **Denormalization (Phi chuẩn hóa dữ liệu có chủ đích):**
   - Hãy tưởng tượng trang chủ cần hiện danh sách 50 suất chiếu kèm tên phim và ảnh poster.
   - Nếu `showtime` chỉ lưu mỗi `movie_id`, mỗi lần khách mở trang chủ, `cinema-service` sẽ phải gọi HTTP sang `movie-service` để hỏi tên và poster. Nếu `movie-service` đang lag hoặc chết → trang lịch chiếu cũng chết theo!
   - Lưu dư (snapshot) `movie_title` và `poster_url` ngay trong bảng `showtime` giúp `GET /api/showtimes` trả kết quả trong **1 câu SQL duy nhất, 0 lời gọi mạng sang service khác**, cực nhanh và chịu lỗi tốt.
   - **Cái giá phải trả (Trade-off phỏng vấn):** Nếu sau này Admin sửa tên phim hoặc đổi ảnh poster bên `movie-service`, dữ liệu cũ trên bảng `showtime` sẽ chưa tự đổi ngay (**Eventual Consistency** — nhất quán sau cùng). Trong hệ thống production lớn, ta sẽ giải quyết bằng cách để `movie-service` bắn sự kiện Kafka (`MovieUpdatedEvent`) để `cinema-service` lắng nghe và cập nhật lại.

---

# CHƯƠNG 2: Bài Toán 1 — Tính Tiền Vé Bằng `BigDecimal` & `SeatType` (Tại Sao Dùng `double` Là "Mất Việc"?)

## 2.1 Ví dụ đời thường: Vì sao máy tính làm toán `0.1 + 0.2` lại bị sai?

Bạn có bao giờ tự hỏi tại sao phép chia `1 / 3` viết ra giấy lại thành `0.333333333...` dài vô tận không? Bởi vì con người đếm bằng **hệ thập phân (cơ số 10)**, mà số 10 không chia hết cho 3. Nếu bạn làm tròn `1/3 ≈ 0.33`, rồi cộng 3 lần `0.33 + 0.33 + 0.33 = 0.99` — tự nhiên **biến mất 0.01**!

Máy tính không đếm bằng 10 ngón tay; máy tính chỉ có hai trạng thái tắt/bật (`0` và `1`), tức là **hệ nhị phân (cơ số 2)**. Kiểu số thực `float` và `double` trong Java (chuẩn IEEE 754) biểu diễn mọi số thập phân dưới dạng tổng các lũy thừa của `1/2, 1/4, 1/8, 1/16...`.
- Trớ trêu thay, số `0.1` (tức `1/10`) trong hệ nhị phân lại là một số vô hạn tuần hoàn: `0.00011001100110011...`!
- Vì bộ nhớ hữu hạn (64 bit cho `double`), máy tính buộc phải cắt cụt ở cuối → tạo ra **sai số làm tròn nhị phân**.
- Hệ quả kinh điển trong Java (bạn có thể mở JShell thử ngay):
  ```java
  System.out.println(0.1 + 0.2);
  // Kết quả KHÔNG phải 0.3, mà là: 0.30000000000000004 !!
  ```

Nếu bạn dùng `double` tính tiền vé xem phim, tính thuế VAT, hoàn tiền hay chốt sổ kế toán cuối tháng với 10 triệu giao dịch:
- Khách mua ghế `75,000` nhân hệ số hoặc giảm giá 10%, cộng dồn lại có thể ra `112500.00000000001` hoặc lệch vài đồng lẻ → **so sánh `paidAmount == totalAmount` trả về `false`**, chặn giao dịch hợp lệ của khách hoặc lệch sổ kế toán ngân hàng!
- Đó là lý do luật bất thành văn trong giới Backend Java là: **CẤM TUYỆT ĐỐI dùng `float` / `double` cho tiền tệ — bắt buộc dùng `BigDecimal` (hoặc số nguyên đơn vị nhỏ nhất như `long` tính theo đồng/cent).**

> **Hiểu bình dân về `BigDecimal`:** Thay vì ép số vào hệ nhị phân, `BigDecimal` lưu số tiền y hệt cách kế toán viết trên giấy: gồm 2 phần — **phần chữ số nguyên không dấu phẩy (`unscaledValue`)** và **vị trí dấu phẩy (`scale`)**. Ví dụ số `1.5` được lưu là `(số nguyên 15, dịch phẩy 1 chữ số)`. Nhờ vậy phép cộng/trừ/nhân thập phân **chính xác tuyệt đối 100%**!

---

## 2.2 Mổ xẻ từng dòng `SeatType.java` và luồng tính giá vé

Hãy mở file thật `cinema-service/src/main/java/com/cinema/cinema/domain/SeatType.java`:

```java
package com.cinema.cinema.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public enum SeatType {
    STANDARD(BigDecimal.ONE),
    VIP(new BigDecimal("1.5")),
    COUPLE(new BigDecimal("2.0"));

    private final BigDecimal multiplier;

    SeatType(BigDecimal multiplier) {
        this.multiplier = multiplier;
    }

    public BigDecimal multiplier() {
        return multiplier;
    }

    /** Computes VND seat price rounded to whole dong (scale 0). */
    public BigDecimal priceFor(BigDecimal basePrice) {
        return basePrice.multiply(multiplier).setScale(0, RoundingMode.HALF_UP);
    }
}
```

Đọc chậm từng chi tiết như một senior mentor đang ngồi cạnh chỉ cho bạn:

1. **Rich Enum (Enum thông minh có hành vi, không chỉ là hằng số vô tri):**
   - Người mới thường chỉ viết `enum SeatType { STANDARD, VIP, COUPLE }` rồi ra ngoài `Service` viết một chuỗi `if / else` hoặc `switch` dài ngoằng ở khắp mọi nơi để nhân giá.
   - Ở đây, mỗi loại ghế **tự mang theo hệ số giá (`multiplier`)** và **tự biết cách tính giá (`priceFor`)**. Mai này rạp mở thêm loại ghế `GOLD_CLASS(new BigDecimal("2.5"))`, bạn chỉ cần thêm đúng 1 dòng trong `SeatType` mà không lo bỏ sót câu `if` nào ở các class khác!
2. **Dòng 8–9: Tại sao truyền chuỗi `"1.5"` và `"2.0"` vào `new BigDecimal(...)`?**
   - Dùng `String` (`"1.5"`) đảm bảo `BigDecimal` đọc chính xác từng ký tự `'1'`, `'.'`, `'5'` chứ không đi qua số thực nhị phân `double`. (Xem Bẫy 1 ngay bên dưới!).
3. **Dòng 23: `basePrice.multiply(multiplier).setScale(0, RoundingMode.HALF_UP)`:**
   - Giả sử `basePrice = 75000` (scale = `0`) và ghế `VIP` có `multiplier = 1.5` (scale = `1`).
   - Kết quả của `75000 * 1.5` trước khi `setScale` là **`112500.0`** (có **1 chữ số sau dấu phẩy**, tức `scale = 1`).
   - Tiền Việt Nam Đồng (VND) không có xu lẻ; cột DB cũng khai báo `base_price NUMERIC(12, 0)` và Entity `Showtime.java` dòng 54 khai báo `@Column(name = "base_price", nullable = false, precision = 12, scale = 0)`.
   - Gọi **`.setScale(0, RoundingMode.HALF_UP)`** có 2 tác dụng:
     - Ép số chữ số sau dấu phẩy về **`0`** (`112500.0` → `112500`).
     - Nếu chẳng may `basePrice` là số lẻ (ví dụ `75001 * 1.5 = 112501.5`), quy tắc **`RoundingMode.HALF_UP`** sẽ làm tròn lên theo kiểu học sinh tiểu học: phần thập phân `>= 0.5` làm tròn lên (`112502`), `< 0.5` làm tròn xuống. *(Trong tài chính ngân hàng Mỹ đôi khi dùng `HALF_EVEN` — Banker's Rounding: `.5` làm tròn về số chẵn gần nhất để tránh thiên lệch thống kê khi cộng hàng triệu giao dịch; còn bán vé VND dùng `HALF_UP` dễ hiểu nhất với khách hàng)*.
4. **Cách giá vé đi tiếp từ Domain ra API & gRPC:**
   - Trong `SeatPriceDto.java` (dòng 16): `seat.getSeatType().priceFor(basePrice)` tính giá cho từng ghế trong 75 ghế của phòng.
   - Trong `ShowtimeGrpcEndpoint.java` (dòng 45 & 54): `.setBasePrice(detail.basePrice().toPlainString())` và `.setPrice(seat.price().toPlainString())`. Chú ý dùng **`.toPlainString()`** (xuất chuỗi thuần `"112500"`, tuyệt đối không xuất dạng khoa học `"1.125E+5"` như `.toString()` đôi khi gặp với số lớn/nhỏ!) và truyền qua gRPC bằng kiểu `string` thay vì `double` để bảo toàn độ chính xác tuyệt đối sang `booking-service`!
5. **Nhớ tính bất biến (Immutability) của `BigDecimal`:**
   - Nhìn `ShowtimeSeeder.java` dòng 106–108:
     ```java
     if (isImax) {
         basePrice = basePrice.add(BigDecimal.valueOf(5_000));
     }
     ```
   - `BigDecimal` là đối tượng **bất biến** (giống `String`). Nếu bạn viết quên dấu gán: `basePrice.add(BigDecimal.valueOf(5_000));` thì `basePrice` **vẫn giữ nguyên giá cũ**, phụ thu IMAX 5.000đ sẽ biến mất không dấu vết!

---

## 2.3 Hai bẫy chết người của `BigDecimal` trong Java (Rất hay ra phỏng vấn!)

### Bẫy 1: `new BigDecimal(0.1)` vs `new BigDecimal("0.1")` / `BigDecimal.valueOf(0.1)`

```java
BigDecimal trap  = new BigDecimal(0.1);    // CHẾT NGƯỜI!
BigDecimal safe1 = new BigDecimal("0.1");  // CHUẨN
BigDecimal safe2 = BigDecimal.valueOf(0.1);// CHUẨN (bên trong gọi Double.toString(0.1) rồi mới tạo BigDecimal!)

System.out.println(trap);  // 0.1000000000000000055511151231257827021181583404541015625
System.out.println(safe1); // 0.1
System.out.println(safe2); // 0.1
```

- **Tại sao `new BigDecimal(0.1)` lại ra một dây số kinh dị vậy?** Vì trước khi chạy vào constructor của `BigDecimal`, số `0.1` đã bị Java ép thành `double` mang sẵn rác nhị phân; constructor `new BigDecimal(double)` bê **nguyên xi giá trị nhị phân thật** đó vào làm giá trị chính xác!
- **Quy tắc sống còn:** Luôn dùng `new BigDecimal("...")` với chuỗi, hoặc `BigDecimal.valueOf(...)` với số nguyên/số thực đã biết.

### Bẫy 2: `.equals()` vs `.compareTo()` — Cạm bẫy khiến Unit Test fail hoặc so sánh tiền bị sai!

Hãy xem đoạn code này — 80% lập trình viên mới học Java sẽ đoán sai kết quả:

```java
BigDecimal a = new BigDecimal("75000");    // unscaledValue = 75000,   scale = 0
BigDecimal b = new BigDecimal("75000.0");  // unscaledValue = 750000,  scale = 1

a.equals(b);            // --> FALSE !! (vì equals kiểm tra CẢ GIÁ TRỊ LẪN SCALE!)
a.compareTo(b) == 0;    // --> TRUE  !! (chỉ so sánh giá trị toán học)
```

Nhìn ngay vào file test thật `SeatPricingAndShowtimeServiceTest.java` (dòng 52–58) để thấy tác giả dự án hiểu rõ cái bẫy này thế nào:

```java
@Test
void seatTypeCalculatesVndPriceWithScaleZero() {
    BigDecimal base = BigDecimal.valueOf(75_000);
    assertThat(SeatType.STANDARD.priceFor(base)).isEqualByComparingTo("75000");
    assertThat(SeatType.VIP.priceFor(base)).isEqualByComparingTo("112500");
    assertThat(SeatType.COUPLE.priceFor(base)).isEqualByComparingTo("150000");
    assertThat(SeatType.VIP.priceFor(base).scale()).isZero();
}
```

- Tác giả dùng **`isEqualByComparingTo(...)`** của AssertJ (bên trong gọi `compareTo() == 0`) để kiểm tra giá trị tiền, rồi tách riêng 1 dòng `assertThat(...scale()).isZero()` để kiểm tra chắc chắn `scale == 0`!
- Một hệ quả phụ nữa: không nên dùng `BigDecimal` làm khóa (`Key`) của `HashMap` hay phần tử của `HashSet` khi chưa chuẩn hóa `scale`, vì `75000` và `75000.0` sẽ bị coi là **2 key khác nhau**!

---

# CHƯƠNG 3: Bài Toán 2 — Thuật Toán Kiểm Tra Trùng Lịch Chiếu (`Overlap Detection`)

## 3.1 Tư duy toán học bình dân: Tại sao chỉ cần ĐÚNG 1 công thức ngắn gọn?

Hãy tưởng tượng bạn quản lý 1 sân bóng mini (hay 1 phòng chiếu phim `Phòng 1 - IMAX`). Đã có 1 đội đặt sân từ **14:00 đến 16:00** (`existing`). Giờ có khách mới muốn đặt một khung giờ `[newStart, newEnd)`. Làm sao máy tính biết có bị trùng lịch hay không?

Người mới lập trình thường lao vào liệt kê từng trường hợp bị trùng: *"nếu bắt đầu nằm giữa..., HOẶC kết thúc nằm giữa..., HOẶC bao trùm..., HOẶC bằng nhau..."* — kết quả là một mớ `if/else` dài 5 dòng rất dễ viết sót!

**Mẹo của dân thuật toán (Tư duy ngược — Phủ định):** Thay vì hỏi *"Khi nào thì TRÙNG?"*, hãy hỏi **"Khi nào thì CHẮC CHẮN KHÔNG TRÙNG?"**
Chỉ có đúng **2 trường hợp** hai khoảng thời gian không hề đụng nhau:
1. Suất cũ **kết thúc trước (hoặc đúng lúc)** suất mới bắt đầu: `existing.end <= newStart`
2. Suất cũ **bắt đầu sau (hoặc đúng lúc)** suất mới kết thúc: `existing.start >= newEnd`

Giờ ta lấy **PHỦ ĐỊNH** của `KHÔNG TRÙNG` theo định luật De Morgan (`!(A OR B)` tương đương `(!A) AND (!B)`):
- Phủ định của `existing.end <= newStart` là **`existing.end > newStart`**
- Phủ định của `existing.start >= newEnd` là **`existing.start < newEnd`**

Kết hợp lại, ta có công thức vàng bất hủ trong mọi hệ thống đặt phòng/đặt vé/lịch họp:

```text
TRÙNG LỊCH  <==>  existing.start < newEnd  AND  existing.end > newStart
```

## 3.2 Trục thời gian ASCII kiểm chứng đủ 5 trường hợp thực tế

Giả sử trong Phòng 1 đã có sẵn suất chiếu cũ **`E`** chạy từ **14:00 → 16:00** (`E.start = 14:00`, `E.end = 16:00`). Ta thử chèn 5 suất mới **`N`** khác nhau:

```text
Trục giờ:    12:00      13:00      14:00      15:00      16:00      17:00      18:00
             |──────────|──────────|──────────|──────────|──────────|──────────|
Suất cũ (E):                       [========== E =========)
                                 14:00                  16:00

[Case 1: Trùng đuôi]    N1:                  [========== N1 =========)   15:00 -> 17:00
  Kiểm tra: E.start(14) < N1.end(17) [TRUE]  AND  E.end(16) > N1.start(15) [TRUE]  ==> TRÙNG!

[Case 2: Trùng đầu]     N2:        [========== N2 =========)             13:00 -> 15:00
  Kiểm tra: E.start(14) < N2.end(15) [TRUE]  AND  E.end(16) > N2.start(13) [TRUE]  ==> TRÙNG!

[Case 3: Bao trùm cũ]   N3:        [================= N3 =================) 13:00 -> 17:00
  Kiểm tra: E.start(14) < N3.end(17) [TRUE]  AND  E.end(16) > N3.start(13) [TRUE]  ==> TRÙNG!

[Case 4: Lọt trong cũ]  N4:                  [=== N4 ===)                14:30 -> 15:30
  Kiểm tra: E.start(14) < N4.end(15:30)[TRUE] AND E.end(16) > N4.start(14:30)[TRUE] ==> TRÙNG!

[Case 5: Vừa khít]      N5:                              [========== N5 =========) 16:00 -> 18:00
  Kiểm tra: E.start(14) < N5.end(18) [TRUE]  AND  E.end(16) > N5.start(16) [FALSE] ==> KHÔNG TRÙNG!
```

> **Chú ý cực đắt ở Case 5:** Nhờ dùng dấu so sánh **nghiêm ngặt (`<` và `>`)** thay vì `<=` và `>=`, một suất kết thúc đúng `16:00` và suất tiếp theo bắt đầu đúng `16:00` sẽ được coi là **hợp lệ (không trùng)**, đúng bản chất toán học của nửa khoảng `[start, end)`. *(Nếu muốn có thêm thời gian dọn phòng 15 phút, chỉ cần cộng thêm 15 phút vào khoảng kiểm tra!)*

---

## 3.3 Mổ xẻ code thật: `ShowtimeRepository.existsOverlapping` & `ShowtimeService.create`

**1. Ở tầng Repository (`ShowtimeRepository.java`, dòng 20–28):**
```java
@Query("""
        SELECT COUNT(s) > 0 FROM Showtime s
        WHERE s.hall.id = :hallId
          AND s.startTime < :endTime
          AND s.endTime > :startTime
        """)
boolean existsOverlapping(@Param("hallId") Long hallId,
                          @Param("startTime") Instant startTime,
                          @Param("endTime") Instant endTime);
```
- `s.hall.id = :hallId`: chỉ kiểm tra các suất chiếu **trong cùng một phòng** (hai phòng khác nhau hoàn toàn có thể chiếu song song cùng giờ!).
- `SELECT COUNT(s) > 0`: trả thẳng `boolean` (`true` nếu có ít nhất 1 suất đè giờ, `false` nếu phòng trống).
- Trong `V1__init.sql` (dòng 42), tác giả đã tạo sẵn **Composite B-Tree Index**:
  ```sql
  CREATE INDEX idx_showtime_hall_window ON showtime (hall_id, start_time, end_time);
  ```
  Nhờ index này, PostgreSQL nhảy thẳng tới đúng các dòng của `hall_id` và lọc theo `start_time` cực nhanh (thậm chí đạt Index-Only Scan khi bảng đủ nhỏ/vacuum tốt) thay vì quét cả bảng!

**2. Ở tầng Service (`ShowtimeService.java`, dòng 78–107):**
```java
@Transactional
public ShowtimeDto create(CreateShowtimeRequest req) {
    // Bước 1: Kiểm tra phòng có tồn tại không (kèm JOIN FETCH cinema để tạo DTO không bị N+1)
    Hall hall = hallRepository.findByIdWithCinema(req.hallId())
            .orElseThrow(() -> ApiException.notFound("Hall", req.hallId()));

    // Bước 2: Hỏi movie-service để xác thực phim tồn tại và lấy thời lượng phim (durationMinutes)
    MovieSummary movie = movieCatalogGateway.getMovieOrThrow(req.movieId());

    // Bước 3: Server TỰ tính endTime — KHÔNG BAO GIỜ tin client gửi endTime lên!
    Instant endTime = req.startTime().plus(Duration.ofMinutes(movie.durationMinutes()));

    // Bước 4: Kiểm tra trùng lịch trong phòng đó -> trùng thì trả 409 Conflict
    if (showtimeRepository.existsOverlapping(hall.getId(), req.startTime(), endTime)) {
        throw ApiException.conflict(
                "SHOWTIME_OVERLAP",
                "Hall %d already has a showtime overlapping [%s, %s]"
                        .formatted(hall.getId(), req.startTime(), endTime)
        );
    }

    // Bước 5: Chuẩn hóa giá vé về scale 0 và lưu xuống DB
    BigDecimal normalizedPrice = req.basePrice().setScale(0, RoundingMode.HALF_UP);
    Showtime showtime = Showtime.builder()
            .movieId(movie.id())
            .movieTitle(movie.title())
            .posterUrl(movie.posterUrl())
            .hall(hall)
            .startTime(req.startTime())
            .endTime(endTime)
            .basePrice(normalizedPrice)
            .hot(req.hot())
            .build();

    return ShowtimeDto.from(showtimeRepository.save(showtime));
}
```
> **Điểm sáng thiết kế ở Bước 3:** Hãy nhìn `CreateShowtimeRequest.java` — client chỉ gửi lên `movieId`, `hallId`, `startTime`, `basePrice`, `hot`, **không hề có field `endTime`**. Server tự lấy `durationMinutes` từ `movie-service` để tính `endTime`. Nhờ đó không bao giờ xảy ra chuyện client gửi nhầm `endTime < startTime` hay phim 166 phút mà đặt lịch có 30 phút!
> Và khi phát hiện trùng lịch, hệ thống ném `ApiException.conflict(...)` → trả về **HTTP `409 Conflict`** với mã lỗi `"SHOWTIME_OVERLAP"` (đã được kiểm chứng trong `SeatPricingAndShowtimeServiceTest.createRejectsOverlappingShowtimeWith409Conflict()`).

---

## 3.4 Góc phỏng vấn nâng cao (2 năm kinh nghiệm): Race Condition khi 2 Admin bấm cùng 1 mili-giây!

Câu hỏi kinh điển của các Senior/Tech Lead khi review hàm `create(...)` ở trên:
> *"Code `existsOverlapping()` của em rất đẹp. Nhưng nếu có **2 Admin** cùng mở màn hình quản trị và **cùng bấm nút Tạo suất chiếu** cho `Phòng 1` lúc `14:00` vào **đúng cùng 1 mili-giây**, điều gì sẽ xảy ra?"*

### Giải thích bình dân về Race Condition (Đua nhau chạy):
Hãy tưởng tượng 2 nhân viên cùng nhìn vào cuốn sổ lịch phòng 1 đang trống ở lúc `14:00`:
- Nhân viên A nhìn sổ: *"À, 14:00 trống!"*
- Đúng lúc đó (khi A chưa kịp đặt bút viết), nhân viên B cũng nhìn sổ: *"À, 14:00 trống!"*
- Sau đó cả A lẫn B đều ghi lịch của mình vào sổ → **Toang! Hai bộ phim chiếu đè lên nhau trong 1 phòng!**

Trong PostgreSQL (mức cô lập mặc định `READ COMMITTED`), quy trình **Check-Then-Act** (`SELECT` kiểm tra rồi mới `INSERT`) diễn ra chính xác như vậy:

```text
Thời gian      Transaction T1 (Admin A)                     Transaction T2 (Admin B)
─────────      ────────────────────────                     ────────────────────────
t = 1ms        BEGIN
t = 2ms                                                     BEGIN
t = 3ms        existsOverlapping(hall=1, 14:00, 16:11)
                 --> kết quả: FALSE (chưa ai commit)
t = 4ms                                                     existsOverlapping(hall=1, 14:00, 16:11)
                                                              --> kết quả: FALSE (T1 chưa commit!)
t = 5ms        INSERT INTO showtime (...)  -- OK!
t = 6ms        COMMIT                      -- OK!
t = 7ms                                                     INSERT INTO showtime (...)  -- CŨNG OK!!
t = 8ms                                                     COMMIT                      -- TRÙNG LỊCH!!
```

Tại sao `UNIQUE` constraint thông thường không cứu được vụ này? Vì `UNIQUE(hall_id, start_time)` chỉ chặn được 2 suất bắt đầu **y hệt từng giây** (`14:00:00` và `14:00:00`), chứ **bó tay hoàn toàn** nếu Admin A đặt `14:00` còn Admin B đặt `14:05`!

### Hai cách giải quyết triệt để ở tầm Production (Trả lời được câu này là ghi điểm tuyệt đối!):

1. **Cách 1 — Vũ khí tối thượng của PostgreSQL: `EXCLUDE USING gist` Constraint!**
   PostgreSQL có một tính năng "ăn đứt" nhiều hệ quản trị CSDL khác: ràng buộc loại trừ theo khoảng thời gian. Chỉ cần thêm vào migration SQL:
   ```sql
   CREATE EXTENSION IF NOT EXISTS btree_gist;

   ALTER TABLE showtime
   ADD CONSTRAINT no_overlapping_showtimes_per_hall
   EXCLUDE USING gist (
       hall_id WITH =,
       tstzrange(start_time, end_time, '[)') WITH &&
   );
   ```
   - Đọc nghĩa từng dòng như tiếng Việt: *"Cấm tuyệt đối sự tồn tại của 2 dòng bất kỳ trong bảng `showtime` có **cùng `hall_id` (`WITH =`)** VÀ **khoảng thời gian `[start_time, end_time)` giao nhau (`WITH &&`)**!"*
   - PostgreSQL tự động xử lý khóa ở mức lõi GiST Index: nếu T1 và T2 chạy song song, **chỉ 1 người thắng**, người thứ 2 lập tức bị DB tống ra lỗi `23P01 exclusion_violation` → Spring ném `DataIntegrityViolationException` → ta catch và trả về **`409 Conflict` (`SHOWTIME_OVERLAP`)**! Bảo vệ **100% ở tầng Database**, kể cả khi chạy 10 instance `cinema-service` song song hay có ai chèn thẳng bằng SQL tay!

2. **Cách 2 — Pessimistic Lock ở dòng cha (`SELECT ... FOR UPDATE` trên `Hall`):**
   - Thay vì gọi `hallRepository.findByIdWithCinema(req.hallId())` thông thường, ta khóa dòng `hall` tương ứng bằng `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`SELECT ... FROM hall WHERE id = ? FOR UPDATE`).
   - Khi Admin A đang tạo lịch cho Phòng 1, dòng `Hall #1` bị khóa lại; Admin B muốn tạo lịch cho Phòng 1 phải **xếp hàng đợi** A commit xong mới được chạy `existsOverlapping`, trong khi Admin C tạo lịch cho Phòng 2 vẫn chạy song song bình thường!
   - **So sánh nhanh:** Cách 2 dễ code trong JPA, còn **Cách 1 (`EXCLUDE USING gist`)** là chân lý "Single Source of Truth" ở tầng DB — dùng kết hợp cả kiểm tra ở Service (thông báo lỗi đẹp) + `EXCLUDE USING gist` ở DB (lưới an toàn cuối cùng) là chuẩn kiến trúc Senior!

---

# CHƯƠNG 4: Bài Toán 3 — Xử Lý Ngày Giờ & Múi Giờ Chuẩn Quốc Tế (`Instant` vs `LocalDate` vs `ZonedDateTime`)

## 4.1 Ví dụ đời thường: Cú sốc "lệch 7 tiếng" khi đưa ứng dụng lên Cloud

Hãy tưởng tượng bạn ở Hà Nội hẹn gọi video cho một người bạn ở London đúng lúc **20:00 tối ngày 22/12/2026 giờ Việt Nam**.
- Khi cả hai cùng bấm nút nghe máy, đồng hồ của bạn chỉ **20:00 ngày 22/12**, còn đồng hồ bạn ở London chỉ **13:00 ngày 22/12**.
- Hai màn hình hiện 2 con số khác nhau, nhưng **cả hai đang sống ở CÙNG MỘT KHOẢNH KHẮC VŨ TRỤ!**

Bây giờ xem sai lầm kinh điển của người mới làm Backend:
- Trên máy laptop ở Việt Nam (`UTC+7`), bạn lưu giờ chiếu phim bằng `LocalDateTime` (`2026-12-22 20:00:00` — **không có thông tin múi giờ**) vào cột `TIMESTAMP` (không có múi giờ) của DB. Chạy trên laptop thấy ngon ơ!
- Đến ngày đưa lên Production trên AWS Singapore (`UTC+8`) hoặc AWS US-East (`UTC+0`) hoặc Docker container (mặc định là **`UTC+0`**):
  - Code chạy `LocalDateTime.now()` trên server Docker trả về `13:00`, so sánh với giờ chiếu `20:00` → tưởng còn 7 tiếng nữa mới chiếu trong khi phim đang chiếu rồi!
  - Hoặc trình duyệt khách ở Việt Nam nhận chuỗi không có múi giờ, tự cộng/trừ lung tung → **giờ chiếu nhảy loạn 7 tiếng!**

### Phân biệt 4 kiểu thời gian cốt lõi trong Java (`java.time`) bằng 1 bảng dễ nhớ:

| Kiểu Java | Ví dụ đời thường | Có múi giờ? | Ví dụ giá trị | Dùng khi nào trong `cinema-service`? |
|---|---|---|---|---|
| **`Instant`** | Dấu thời gian tuyệt đối trên trục vũ trụ (luôn quy về mốc UTC / Greenwich) | Có (cố định **UTC**) | `2026-12-22T13:30:00Z` | **Lưu mọi mốc sự kiện vào DB** (`startTime`, `endTime`, `createdAt`) & truyền qua API/gRPC |
| **`LocalDate`** | Một tờ lịch treo tường (chỉ có ngày-tháng-năm, không có giờ) | Không | `2026-12-22` | Bộ lọc ngày khách chọn trên UI (`?date=2026-12-22`), ngày phát hành phim |
| **`LocalTime`** | Đồng hồ báo thức đặt lặp lại mỗi ngày (chỉ có giờ-phút) | Không | `20:30` | Khung giờ chiếu cố định mỗi ngày trong `ShowtimeSeeder` (`DAILY_SLOTS`) |
| **`ZonedDateTime`** | Đồng hồ treo tường gắn kèm tên thành phố (biết cả quy tắc giờ mùa hè DST) | Có (ví dụ `Asia/Ho_Chi_Minh`) | `2026-12-22T20:30:00+07:00[Asia/Ho_Chi_Minh]` | **Cầu nối chuyển đổi** giữa lịch của người dùng Việt Nam (`LocalDate`) và mốc UTC (`Instant`) |

### Quy tắc vàng 3 lớp (Golden Rule) mà `cinema-service` áp dụng triệt để:
1. **Lớp Database (`V1__init.sql` dòng 33–34):** Luôn dùng **`TIMESTAMPTZ`** (`TIMESTAMP WITH TIME ZONE`). PostgreSQL luôn chuẩn hóa và lưu dưới dạng microsecond tính từ mốc UTC.
2. **Lớp Hibernate (`application.yml` dòng 19–21):** Khóa cứng **`hibernate.jdbc.time_zone: UTC`** — bất kể máy chủ chạy ở Mỹ, Nhật hay laptop Việt Nam, JDBC driver luôn giao tiếp với DB bằng UTC!
3. **Lớp Java Entity (`Showtime.java` dòng 49, 52, 61):** Dùng **`Instant`**. Chỉ khi nào cần hiển thị cho người dùng hoặc nhận bộ lọc "ngày hôm nay theo lịch Việt Nam", ta mới chuyển đổi sang `ZoneId.of("Asia/Ho_Chi_Minh")`!

---

## 4.2 Mổ xẻ từng dòng cách `ShowtimeService` lọc suất chiếu theo ngày Việt Nam

Hãy xem `ShowtimeController.java` (dòng 34–41) và `ShowtimeService.java` (dòng 30 & 47–62):

```java
// ShowtimeController.java
@GetMapping
public List<ShowtimeDto> search(
        @RequestParam(required = false) Long movieId,
        @RequestParam(required = false) Long cinemaId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
    return showtimeService.search(movieId, cinemaId, date);
}
```

```java
// ShowtimeService.java
public static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

@Transactional(readOnly = true)
public List<ShowtimeDto> search(Long movieId, Long cinemaId, LocalDate date) {
    Instant fromInclusive = null;
    Instant toExclusive = null;
    if (date != null) {
        fromInclusive = date.atStartOfDay(VIETNAM_ZONE).toInstant();
        toExclusive = date.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant();
    }
    return showtimeRepository
            .findAll(
                    ShowtimeRepository.withFilters(movieId, cinemaId, fromInclusive, toExclusive),
                    Sort.by(Sort.Direction.ASC, "startTime", "id"))
            .stream()
            .map(ShowtimeDto::from)
            .toList();
}
```

Hãy theo dõi từng bước biến đổi khi khách hàng ở Việt Nam gửi `GET /api/showtimes?date=2026-12-22`:

```text
Khách chọn trên lịch VN:   Ngày 22/12/2026 (từ 00:00:00 đến sát 24:00:00 giờ Việt Nam UTC+7)
                                               │
            ┌──────────────────────────────────┴──────────────────────────────────┐
            ▼                                                                     ▼
date.atStartOfDay(VIETNAM_ZONE)                                date.plusDays(1).atStartOfDay(VIETNAM_ZONE)
= 2026-12-22 00:00:00 +07:00                                   = 2026-12-23 00:00:00 +07:00
            │ .toInstant() (trừ 7 tiếng về UTC)                                   │ .toInstant()
            ▼                                                                     ▼
fromInclusive = 2026-12-21T17:00:00Z                           toExclusive = 2026-12-22T17:00:00Z

SQL sinh ra:  WHERE start_time >= '2026-12-21T17:00:00Z'
                AND start_time <  '2026-12-22T17:00:00Z'
```

### Hai bí quyết cực tinh tế ẩn trong 2 dòng code ngắn ngủi này:

1. **Tại sao dùng nửa khoảng `[fromInclusive, toExclusive)` (`>=` và `<`) thay vì `BETWEEN '00:00:00' AND '23:59:59'`?**
   - Nếu bạn viết `<= 23:59:59`, một suất chiếu bắt đầu lúc `23:59:59.500` sẽ bị **rơi lọt hố**! Nếu bạn viết `<= 23:59:59.999999`, thì khi DB nâng độ chính xác sang nanosecond hoặc database khác nhau làm tròn microsecond sẽ gây lỗi biên.
   - Dùng **`>= 00:00 ngày hôm nay`** và **`< 00:00 ngày hôm sau`** sạch sẽ tuyệt đối, bao phủ từng nanosecond của cả ngày mà không bao giờ trùng với ngày tiếp theo!
2. **Tại sao KHÔNG viết thẳng trong SQL: `WHERE DATE(start_time AT TIME ZONE 'Asia/Ho_Chi_Minh') = '2026-12-22'`?** *(Câu hỏi SQL Tuning phỏng vấn cực hay!)*
   - B-Tree Index (`idx_showtime_start_time` và `idx_showtime_movie_start`) sắp xếp dữ liệu theo **giá trị gốc của cột `start_time`**.
   - Nếu bạn bọc cột `start_time` trong một hàm (`DATE(...)`, `AT TIME ZONE ...`), câu điều kiện trở nên **không SARGable** (Search ARGument-able): PostgreSQL không thể tra cây B-Tree được nữa, buộc phải **quét toàn bộ bảng (Sequential Scan)** từ dòng 1 đến dòng cuối! Với bảng có 5 triệu suất chiếu, query chậm gấp hàng trăm lần.
   - Khi ta đổi ngày Việt Nam thành cặp mốc UTC ở tầng Java, câu SQL giữ nguyên cột `start_time` **đứng trần** (`start_time >= ? AND start_time < ?`) → PostgreSQL bật ngay **Index Range Scan** siêu tốc!

---

# CHƯƠNG 5: Bài Toán 4 — Tìm Kiếm Lọc Động Với JPA `Specification` (`ShowtimeRepository.withFilters`)

## 5.1 Ví dụ đời thường: Nỗi ác mộng "bùng nổ tổ hợp" khi làm màn hình lọc tìm kiếm

Trên màn hình đặt vé của CGV, người dùng có **3 ô bộ lọc tùy chọn** — muốn chọn ô nào thì chọn, không chọn thì để trống (`null`):
1. Lọc theo Phim (`movieId`)
2. Lọc theo Rạp (`cinemaId`)
3. Lọc theo Ngày (`date`)

Nếu bạn mới học Spring Data JPA và chỉ biết viết hàm theo tên (Derived Query Methods), bạn sẽ phải viết bao nhiêu hàm trong `ShowtimeRepository`?
- 0 bộ lọc: `findAll()`
- 1 bộ lọc: `findByMovieId`, `findByHallCinemaId`, `findByStartTimeBetween` (3 hàm)
- 2 bộ lọc: `findByMovieIdAndHallCinemaId`, `findByMovieIdAndStartTimeBetween`, `findByHallCinemaIdAndStartTimeBetween` (3 hàm)
- 3 bộ lọc: `findByMovieIdAndHallCinemaIdAndStartTimeBetween` (1 hàm)

Tổng cộng $2^3 = 8$ hàm và 8 nhánh `if/else`! Hôm sau sếp bảo: *"Thêm cho anh bộ lọc theo thành phố (`city`), suất HOT (`hot`), định dạng IMAX (`hallName`) nữa nhé!"* — lập tức số tổ hợp nhảy vọt lên $2^6 = \mathbf{64}$ **hàm**! Đó gọi là **Combinatorial Explosion (Bùng nổ tổ hợp)**.

**Giải pháp của Spring Data JPA:** **`Specification<T>`** (xây dựng trên JPA Criteria API).
Hãy hình dung `Specification` như **một chiếc khay lắp ghép mảnh Lego**: có 3 mảnh điều kiện tùy chọn; khách điền ô nào thì ta nhặt đúng mảnh Lego đó gắn vào câu `WHERE`, ô nào `null` thì bỏ qua, cuối cùng nối tất cả bằng `AND` và nhờ Hibernate dịch thành **1 câu SQL sạch sẽ, an toàn tuyệt đối chống SQL Injection**!

---

## 5.2 Mổ xẻ từng dòng `ShowtimeRepository.withFilters(...)`

Trước tiên, nhìn dòng 16 của `ShowtimeRepository.java`:
```java
public interface ShowtimeRepository
        extends JpaRepository<Showtime, Long>, JpaSpecificationExecutor<Showtime> {
```
Chính việc kế thừa thêm **`JpaSpecificationExecutor<Showtime>`** đã tặng miễn phí cho `ShowtimeRepository` các hàm `findAll(Specification, Sort)`, `findAll(Specification, Pageable)`, `count(Specification)`...

Bây giờ ta đọc kỹ **từng dòng** của hàm `withFilters` (dòng 33–58):

```java
static Specification<Showtime> withFilters(
        Long movieId, Long cinemaId, Instant fromInclusive, Instant toExclusive) {

    return (root, query, cb) -> {
        // PHẦN 1: JOIN & FETCH chống lỗi N+1 Query (và chống crash khi chạy query COUNT!)
        Join<?, ?> hallJoin;
        if (Long.class != query.getResultType() && long.class != query.getResultType()) {
            Fetch<Object, Object> hallFetch = root.fetch("hall", JoinType.INNER);
            hallFetch.fetch("cinema", JoinType.INNER);
            hallJoin = (Join<?, ?>) hallFetch;
        } else {
            hallJoin = root.join("hall", JoinType.INNER);
        }

        // PHẦN 2: Nhặt từng mảnh Lego điều kiện WHERE nếu tham số khác null
        var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
        if (movieId != null) {
            predicates.add(cb.equal(root.get("movieId"), movieId));
        }
        if (cinemaId != null) {
            predicates.add(cb.equal(hallJoin.get("cinema").get("id"), cinemaId));
        }
        if (fromInclusive != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), fromInclusive));
        }
        if (toExclusive != null) {
            predicates.add(cb.lessThan(root.get("startTime"), toExclusive));
        }

        // PHẦN 3: Ghép tất cả mảnh Lego bằng phép AND
        return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
    };
}
```

### Giải mã 5 chi tiết cực hay mà người mới cần nắm chắc:

1. **Ba tham số thần kỳ `(root, query, cb)` là gì?**
   - **`root` (`Root<Showtime>`):** Đại diện cho bảng gốc đang truy vấn (`FROM showtime s`). Gọi `root.get("movieId")` nghĩa là trỏ vào cột `s.movie_id`.
   - **`query` (`CriteriaQuery<?>`):** Đại diện cho toàn bộ câu truy vấn (`SELECT ... FROM ... WHERE ...`), cho ta biết câu query này sắp trả về kiểu gì (`Showtime.class` hay `Long.class`).
   - **`cb` (`CriteriaBuilder`):** "Hộp đồ nghề" tạo các phép toán so sánh: `cb.equal` (`=`), `cb.greaterThanOrEqualTo` (`>=`), `cb.lessThan` (`<`), `cb.and` (`AND`)...

2. **Tại sao phải có `root.fetch("hall", ...)` và `hallFetch.fetch("cinema", ...)`? (Chống N+1 Query!)**
   - Quay lại `ShowtimeDto.from(showtime)` (dòng 23–24):
     ```java
     var hall = showtime.getHall();
     var cinema = hall.getCinema();
     ```
   - Vì ta đặt `FetchType.LAZY` trên cả `Showtime.hall` và `Hall.cinema`, nếu câu query tìm kiếm không có `fetch`:
     - Hibernate chạy 1 câu SQL lấy 100 `Showtime`.
     - Khi lặp qua 100 suất chiếu để chuyển thành `ShowtimeDto`, mỗi lần gọi `showtime.getHall()` và `hall.getCinema()` sẽ kích hoạt thêm **hàng chục đến hàng trăm câu SQL lẻ tẻ** (bài toán kinh điển **N+1 Query**)!
   - Khi có `root.fetch("hall").fetch("cinema")`, Hibernate gom hết vào **ĐÚNG 1 CÂU SQL duy nhất** (`SELECT s.*, h.*, c.* FROM showtime s INNER JOIN hall h ... INNER JOIN cinema c ...`).

3. **Chi tiết "Senior-level" ở dòng 36: `if (Long.class != query.getResultType() && long.class != query.getResultType())`**
   - Điều gì xảy ra nếu ai đó dùng lại chính `Specification` này để đếm (`showtimeRepository.count(spec)`) hoặc phân trang (`showtimeRepository.findAll(spec, pageable)`)?
   - Khi phân trang, Spring Data tự sinh thêm 1 câu `SELECT COUNT(s.id) FROM showtime s ...` có kiểu trả về là **`Long.class`**.
   - Hibernate **cấm tuyệt đối** dùng `JOIN FETCH` trong câu `SELECT COUNT(...)` (vì câu `COUNT` chỉ trả 1 con số, không trả entity `Showtime` để gắn `Hall`/`Cinema` vào) → sẽ nổ ngay `IllegalArgumentException / QueryException`!
   - Nhờ câu `if` bảo vệ này:
     - Truy vấn lấy dữ liệu (`Showtime.class`): dùng `root.fetch(...)` để tải sẵn chống N+1, sau đó **ép kiểu `hallJoin = (Join<?, ?>) hallFetch`** để **tái sử dụng luôn bảng `hall` đã join** cho điều kiện lọc `cinemaId` (tránh tạo ra 2 lần `INNER JOIN hall` thừa thãi!).
     - Truy vấn đếm (`Long.class` / `long.class`): chỉ dùng `root.join("hall", JoinType.INNER)` (JOIN thường, không FETCH) để vẫn lọc được theo `cinemaId` mà không bị Hibernate báo lỗi!

4. **Nếu cả 3 bộ lọc đều `null` thì sao?**
   - Danh sách `predicates` rỗng → `cb.and(new Predicate[0])` trong JPA trả về một **Conjunction luôn đúng (`1=1`)** → câu SQL không có mệnh đề `WHERE` thừa, trả về toàn bộ danh sách suất chiếu gọn gàng!

5. **Sắp xếp ổn định (`Sort.by(Sort.Direction.ASC, "startTime", "id")` ở `ShowtimeService.java` dòng 58):**
   - Tại sao ngoài `"startTime"` lại thêm `"id"` ở cuối? Vì 4 phòng chiếu đều có suất bắt đầu đúng `10:00`. Nếu chỉ `ORDER BY start_time`, thứ tự giữa 4 phòng đó không xác định (lúc hiện Phòng 1 trước, lúc hiện Phòng 3 trước). Thêm `"id"` làm **tie-breaker (phá vỡ thế hòa)** giúp kết quả luôn cố định và chuẩn chỉnh nhất là khi mở rộng sang phân trang sau này!

---

# CHƯƠNG 6: Bài Toán 5 — `ShowtimeSeeder` (`ApplicationRunner`) & Thiết Kế REST `PATCH` Cho Suất Hot

## 6.1 `ApplicationRunner` là gì & Khái niệm "Idempotent Seeder" (`ShowtimeSeeder.java`)

### Ví dụ đời thường:
Mỗi sáng mở quán cà phê, nhân viên luôn đi qua 3 bước theo thứ tự:
1. Bật cầu dao điện, khởi động máy pha cà phê (Spring Boot tạo các Bean, mở kết nối DB).
2. Xếp bàn ghế cố định sẵn có (Flyway chạy `V1__init.sql` tạo bảng & `V2__seed.sql` nạp rạp, phòng, 300 ghế).
3. Kiểm tra tủ bánh trưng bày: **nếu chưa có bánh của tuần này thì nướng mẻ bánh mới cho 7 ngày tới; còn nếu đã có sẵn bánh rồi thì thôi, KHÔNG nướng chồng thêm!** → Đây chính là **`ApplicationRunner` kết hợp Idempotent Seeder**!

### Tại sao không seed suất chiếu bằng SQL tĩnh trong `V2__seed.sql` mà phải viết bằng Java?
- Rạp, phòng và ghế là dữ liệu cố định quanh năm nên để trong `V2__seed.sql` là chuẩn.
- Nhưng **suất chiếu phụ thuộc vào ngày hôm nay (`LocalDate.now()`)**! Nếu viết cứng ngày `2026-01-01` trong file SQL, đến tháng 12 bạn mở app lên sẽ thấy toàn suất chiếu quá khứ, không có suất nào để đặt vé!
- `ShowtimeSeeder` chạy bằng Java nên luôn tự động tạo lịch chiếu cho **hôm nay + 6 ngày tiếp theo (7 ngày tương lai)** bất cứ khi nào bạn chạy dự án!

### Mổ xẻ những dòng code đắt giá nhất trong `ShowtimeSeeder.java`:

```java
@Component
@ConditionalOnProperty(prefix = "app.seeder", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ShowtimeSeeder implements ApplicationRunner {
    ...
    // 3h30m spacing guarantees zero overlaps even for the longest movie (166m) + turnaround
    private static final List<LocalTime> DAILY_SLOTS = List.of(
            LocalTime.of(10, 0), LocalTime.of(13, 30), LocalTime.of(17, 0), LocalTime.of(20, 30)
    );
    ...
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (showtimeRepository.existsByStartTimeAfter(Instant.now())) {
            log.info("Future showtimes already exist; skipping ShowtimeSeeder");
            return;
        }
        List<Hall> halls = hallRepository.findAllWithCinema();
        if (halls.isEmpty()) { ... return; }

        LocalDate today = LocalDate.now(ShowtimeService.VIETNAM_ZONE);
        List<Showtime> toInsert = new ArrayList<>();

        for (int dayOffset = 0; dayOffset < 7; dayOffset++) {
            LocalDate date = today.plusDays(dayOffset);
            int hotHallIndex = dayOffset % halls.size();

            for (int hallIdx = 0; hallIdx < halls.size(); hallIdx++) {
                Hall hall = halls.get(hallIdx);
                boolean isImax = hall.getName().toUpperCase().contains("IMAX");

                for (int slotIdx = 0; slotIdx < DAILY_SLOTS.size(); slotIdx++) {
                    int movieIdx = (dayOffset * 3 + hallIdx * DAILY_SLOTS.size() + slotIdx) % SEED_MOVIES.size();
                    SeedMovie movie = SEED_MOVIES.get(movieIdx);

                    Instant start = date.atTime(DAILY_SLOTS.get(slotIdx))
                            .atZone(ShowtimeService.VIETNAM_ZONE)
                            .toInstant();
                    Instant end = start.plus(Duration.ofMinutes(movie.durationMinutes()));

                    BigDecimal basePrice = SLOT_PRICES.get(slotIdx);
                    if (isImax) {
                        basePrice = basePrice.add(BigDecimal.valueOf(5_000));
                    }
                    boolean hot = (hallIdx == hotHallIndex) && (slotIdx == DAILY_SLOTS.size() - 1);
                    toInsert.add(Showtime.builder()...build());
                }
            }
        }
        showtimeRepository.saveAll(toInsert);
    }
}
```

Đọc kỹ **5 bài học thực chiến** rút ra từ file này:
1. **`ApplicationRunner` chạy lúc nào trong vòng đời Spring Boot?**
   - Chạy **sau cùng**, khi `ApplicationContext` đã khởi tạo đầy đủ mọi Bean, Flyway đã migrate xong và Proxy `@Transactional` đã hoạt động hoàn chỉnh!
   - *(So với `@PostConstruct`: lúc `@PostConstruct` chạy, Spring Proxy cho `@Transactional` đôi khi chưa được bọc xong, nên gọi code có `@Transactional` trong `@PostConstruct` dễ bị bỏ qua transaction! Do đó khởi chạy logic DB lúc startup luôn ưu tiên `ApplicationRunner` hoặc `ApplicationReadyEvent`.)*
2. **Công tắc `@ConditionalOnProperty`:**
   - Trong `application.yml`, `app.seeder.enabled: true`. Khi viết Integration Test hoặc deploy lên môi trường Production thật (không muốn tự đẻ dữ liệu mẫu), chỉ cần đặt `app.seeder.enabled=false` — Spring thậm chí **không thèm tạo Bean `ShowtimeSeeder`**!
3. **Tính lũy đẳng — Idempotent Seeder (dòng 74):**
   - `if (showtimeRepository.existsByStartTimeAfter(Instant.now())) return;`
   - Khởi động app lần 1: DB chưa có suất tương lai → tạo **7 ngày × 4 phòng × 4 khung giờ = 112 suất chiếu** (tốn 1 transaction duy nhất nhờ `saveAll(toInsert)`).
   - Restart app lần 2, lần 3, lần 10: `existsByStartTimeAfter(Instant.now())` trả `true` → thoát ngay! Không bao giờ xảy ra thảm họa nhân bản thành 224, 336 suất trùng nhau!
4. **Khoảng cách 3 tiếng 30 phút (210 phút) & `SEED_MOVIES` cục bộ:**
   - Phim dài nhất trong 7 phim là *Dune: Hành Tinh Cát - Phần Hai* (`166` phút), cộng thêm 44 phút dọn rạp = `210` phút → 112 suất tạo ra chắc chắn **0 xung đột**.
   - Tại sao lại copy cứng 7 bộ phim vào `SEED_MOVIES` thay vì gọi HTTP sang `movie-service`? Vì khi bật toàn hệ thống bằng Docker Compose, `cinema-service` có thể khởi động xong **trước** `movie-service`! Nếu lúc startup mà phụ thuộc cuộc gọi mạng sang service khác → app sẽ sập dây chuyền khi boot (**Startup Coupling** — lỗi thiết kế Microservice rất hay bị hỏi!).
5. **Bật đúng 1 suất `hot` mỗi ngày ở khung giờ vàng `20:30`:**
   - Dòng 90 & 111 xoay vòng phòng hot theo từng ngày (`dayOffset % halls.size()`) để người học luôn có suất chiếu `hot = true` để thử tính năng phòng chờ ảo (Virtual Queue) ở `booking-service`.

---

## 6.2 Thiết kế REST `PATCH /api/showtimes/{id}/hot` (`PUT` vs `PATCH`) & Cầu nối `MovieCatalogGateway`

Hãy xem `ShowtimeController.java` (dòng 57–62) và `ShowtimeService.java` (dòng 109–115):

```java
// ShowtimeController.java
@PatchMapping("/{id}/hot")
@PreAuthorize("hasRole('ADMIN')")
@Operation(summary = "Toggle hot showtime flag for virtual queue enforcement (ADMIN)")
public ShowtimeDto updateHotFlag(@PathVariable Long id, @RequestParam("value") boolean value) {
    return showtimeService.updateHotFlag(id, value);
}

// ShowtimeService.java
@Transactional
public ShowtimeDto updateHotFlag(Long id, boolean hot) {
    Showtime showtime = showtimeRepository.findByIdWithHallAndCinema(id)
            .orElseThrow(() -> ApiException.notFound("Showtime", id));
    showtime.setHot(hot);
    return ShowtimeDto.from(showtimeRepository.save(showtime));
}
```

### Phân biệt `PUT` vs `PATCH` cho người mới (bằng ví dụ tờ đơn hành chính):
- **`PUT` (Thay thế toàn bộ):** Giống như bạn muốn đổi số điện thoại trên hồ sơ, nhưng cơ quan bắt bạn **viết lại nguyên tờ khai mới từ đầu đến cuối** (họ tên, địa chỉ, CCCD, số điện thoại...). Nếu bạn bỏ trống ô địa chỉ, nó bị ghi đè thành trống luôn! (Ví dụ: `PUT /api/movies/{id}` ở Ngày 11 nhận nguyên `MovieRequest`).
- **`PATCH` (Cập nhật từng phần):** Giống như bạn **chỉ gạch sửa đúng 1 ô duy nhất** trên tờ hồ sơ (ở đây chỉ bật/tắt cờ `hot = true/false`), toàn bộ `movieId`, `hall`, `startTime`, `basePrice` giữ nguyên không đụng tới!

| Tiêu chí | `POST` | `PUT` | `PATCH` |
|---|---|---|---|
| **Mục đích** | Tạo mới tài nguyên | Thay thế **toàn bộ** tài nguyên | Cập nhật **một phần** tài nguyên |
| **Ví dụ trong dự án** | `POST /api/showtimes` | `PUT /api/movies/{id}` | `PATCH /api/showtimes/{id}/hot?value=true` |
| **Idempotent?** (Gọi nhiều lần kết quả giống nhau?) | **Không** (tạo thêm bản ghi hoặc lỗi `409`) | **Có** | **Tùy thiết kế!** (`set hot = true` là Idempotent; nhưng kiểu `toggle` đảo ngược `!hot` hay `count + 1` thì **KHÔNG** Idempotent!) |

> **Tinh tế trong thiết kế của `cinema-service`:** Chú ý endpoint nhận rõ `@RequestParam("value") boolean value` (`?value=true` hoặc `?value=false`) thay vì kiểu bấm 1 cái là tự lật ngược (`!showtime.isHot()`)! Tại sao? Vì nếu mạng chập chờn và trình duyệt Admin lỡ gửi lại request `PATCH /api/showtimes/42/hot?value=true` 2 lần, kết quả cuối cùng **vẫn là `hot = true`** (đảm bảo **Idempotent**)! Nếu thiết kế kiểu toggle lật ngược, gửi 2 lần sẽ biến `true → false` ngoài ý muốn!

### Giới thiệu nhẹ cầu nối sang Tuần 4: `MovieCatalogGateway` trong `ShowtimeService.create`
Quay lại dòng 83 của `ShowtimeService.java`:
```java
MovieSummary movie = movieCatalogGateway.getMovieOrThrow(req.movieId());
```
Tại sao `ShowtimeService` không gọi thẳng `MovieServiceClient` (OpenFeign) mà đi qua một lớp bọc **`MovieCatalogGateway`**?
- Hãy tưởng tượng `MovieCatalogGateway` là **một cầu dao điện thông minh (Resilience4j `@CircuitBreaker`)**:
  - Khi Admin nhập sai `movieId = 99999` → `movie-service` trả `404` → `MovieCatalogGateway` bắt `FeignException.NotFound`, ném `ApiException.notFound("Movie", 99999)`. Nhờ cấu hình `ignore-exceptions: com.cinema.common.web.ApiException` trong `application.yml`, lỗi nhập sai của user **không bị tính là lỗi hệ thống** nên không làm ngắt cầu dao!
  - Khi `movie-service` bị treo hoặc chết thật (50% cuộc gọi lỗi trong cửa sổ 10 cuộc gọi) → cầu dao **ngắt (OPEN)** trong 15 giây, lập tức gọi `movieServiceUnavailable(...)` trả về **`503 Service Unavailable`** siêu nhanh thay vì bắt Admin đợi hết timeout!
- Ở **Tuần 4 (Resilience & Inter-service Communication)**, chúng ta sẽ giải phẫu toàn bộ cơ chế OpenFeign, Circuit Breaker 3 trạng thái (`CLOSED → OPEN → HALF_OPEN`) và gRPC trong hệ thống!

---

# CHƯƠNG 7: Bài Tập Đọc Code Thực Chiến & 10 Câu Hỏi Phỏng Vấn Ăn Điểm

## 7.1 Ba tình huống đọc code & tự suy luận (Tự nghĩ trước khi bấm xem đáp án!)

### Tình huống 1 — "Mất tích 5.000đ IMAX & Test bị FAIL bí ẩn"
Một thực tập sinh sửa code ở hai chỗ trong `cinema-service`:
1. Trong `ShowtimeSeeder.java`:
   ```java
   BigDecimal basePrice = SLOT_PRICES.get(slotIdx);
   if (isImax) {
       basePrice.add(BigDecimal.valueOf(5_000));
   }
   ```
2. Trong `SeatPricingAndShowtimeServiceTest.java`:
   ```java
   BigDecimal vipPrice = SeatType.VIP.priceFor(BigDecimal.valueOf(75_000));
   assertThat(vipPrice.equals(new BigDecimal("112500.0"))).isTrue();
   ```
**Hỏi:** Cả hai đoạn code trên có lỗi gì? Khi chạy thật sẽ xảy ra chuyện gì?

<details>
<summary>Bấm để xem đáp án phân tích chi tiết</summary>

1. **Lỗi 1 (Mất 5.000đ phụ thu IMAX):** `BigDecimal` là đối tượng **bất biến (immutable)**. Hàm `basePrice.add(...)` không thay đổi `basePrice` hiện tại mà trả về một đối tượng `BigDecimal` **mới**. Vì không gán lại `basePrice = basePrice.add(...)`, kết quả mới bị vứt vào sọt rác → phòng IMAX bị bán bằng giá phòng 2D thường!
2. **Lỗi 2 (Test FAIL dù giá trị đều là 112.500):** `SeatType.VIP.priceFor(...)` đã gọi `.setScale(0, RoundingMode.HALF_UP)` nên `vipPrice` là `112500` (**`scale = 0`**). Còn `new BigDecimal("112500.0")` có **`scale = 1`**. Hàm `.equals()` của `BigDecimal` so sánh **cả giá trị lẫn scale**, nên trả về **`false`**! Phải dùng `vipPrice.compareTo(new BigDecimal("112500.0")) == 0` hoặc AssertJ `.isEqualByComparingTo(...)`.

</details>

---

### Tình huống 2 — "Suất chiếu lúc nửa đêm 00:15 rơi vào ngày nào?"
Admin tạo một suất chiếu muộn (midnight show) chiếu vào lúc **00:15 sáng ngày 23/12/2026 theo giờ Việt Nam (`UTC+7`)**.
**Hỏi:**
1. Giá trị `start_time` lưu trong cột `TIMESTAMPTZ` của PostgreSQL (quy về UTC) là ngày giờ nào?
2. Khi khách hàng ở Việt Nam mở web lọc lịch ngày 22 (`GET /api/showtimes?date=2026-12-22`), suất chiếu này có xuất hiện không? Còn khi lọc ngày 23 (`?date=2026-12-23`) thì sao?

<details>
<summary>Bấm để xem đáp án phân tích chi tiết</summary>

1. **Giá trị UTC trong DB:** Lấy `2026-12-23 00:15:00 +07:00` trừ đi 7 tiếng → **`2026-12-22T17:15:00Z`**! (Chú ý: theo giờ UTC thì nó nằm ở **ngày 22**, dù ở Việt Nam đã sang rạng sáng ngày 23!).
2. **Kết quả lọc theo `ShowtimeService.search(...)`:**
   - Khi lọc `?date=2026-12-22`:
     - `fromInclusive = 2026-12-21T17:00:00Z`
     - `toExclusive   = 2026-12-22T17:00:00Z`
     - So sánh: `2026-12-22T17:15:00Z < 2026-12-22T17:00:00Z` là **FALSE** → **KHÔNG xuất hiện ở ngày 22!**
   - Khi lọc `?date=2026-12-23`:
     - `fromInclusive = 2026-12-22T17:00:00Z`
     - `toExclusive   = 2026-12-23T17:00:00Z`
     - So sánh: nằm trọn trong `[17:00Z ngày 22, 17:00Z ngày 23)` → **XUẤT HIỆN ĐÚNG Ở NGÀY 23!**
   - *Bài học:* Nếu ai đó ngây thơ cắt chuỗi ngày UTC (`DATE(start_time) = '2026-12-22'`), suất 00:15 sáng ngày 23 sẽ bị nhảy nhầm sang ngày 22 ngay lập tức!

</details>

---

### Tình huống 3 — "Bắt lỗi Code Review trên `ShowtimeRepository` và `CinemaService`"
1. Nếu một lập trình viên nghĩ rằng đoạn `if (Long.class != query.getResultType() && long.class != query.getResultType())` trong `ShowtimeRepository.withFilters(...)` rườm rà quá nên **xóa đi**, chỉ giữ lại `root.fetch("hall")` + `hallFetch.fetch("cinema")`. Sau này team nâng cấp API `GET /api/showtimes` thành phân trang (`showtimeRepository.findAll(spec, PageRequest.of(0, 20))`). Chuyện gì sẽ xảy ra?
2. Mở `CinemaService.java` dòng 42–44:
   ```java
   return hallRepository.findByCinemaIdOrderByIdAsc(cinemaId).stream()
           .map(hall -> HallDto.from(hall, seatRepository.countByHallId(hall.getId())))
           .toList();
   ```
   Bạn có nhìn thấy một **điểm hiệu năng nhỏ (N+1)** ở đoạn code thật này không? Tại sao hiện tại nó vẫn chạy nhanh, và nếu một rạp có 50 phòng thì nên tối ưu thế nào?

<details>
<summary>Bấm để xem đáp án phân tích chi tiết</summary>

1. **Xóa check `query.getResultType()` sẽ gây CRASH khi phân trang:** Khi gọi `findAll(spec, pageable)`, Spring Data JPA tự chạy **2 câu query**: câu 1 lấy dữ liệu (`ResultType = Showtime.class`), câu 2 đếm tổng số dòng (`SELECT COUNT(...)`, `ResultType = Long.class`). Ở câu 2, Hibernate thấy `FETCH JOIN` trên một câu `COUNT` (không chọn entity `Showtime` ở mệnh đề `SELECT`) sẽ ném ngay lỗi runtime `QueryException` / `SemanticException`! Do đó dòng `if` kiểm tra `query.getResultType()` cực kỳ cần thiết.
2. **Code review `CinemaService.listHallsByCinema`:**
   - Đúng là đang có **N+1 câu `SELECT COUNT(*)`**: 1 câu `existsById`, 1 câu lấy danh sách `N` phòng, rồi trong `.map(...)` gọi `seatRepository.countByHallId(hall.getId())` thêm **`N` lần nữa**!
   - Hiện tại mỗi rạp chỉ có 2 phòng (nên chỉ thêm 2 câu query có index `idx_seat_hall_id`, mất chưa tới 1ms) — chấp nhận được ở quy mô nhỏ.
   - Nhưng nếu 1 cụm rạp khổng lồ có 50 phòng, ta tối ưu thành **đúng 1 câu SQL** bằng JPQL Projection có `LEFT JOIN` + `GROUP BY`:
     ```sql
     SELECT h.id, h.name, h.rows, h.cols, COUNT(s.id)
     FROM hall h LEFT JOIN seat s ON s.hall_id = h.id
     WHERE h.cinema_id = :cinemaId
     GROUP BY h.id ORDER BY h.id ASC
     ```
   - Tự phát hiện được điểm tối ưu ngay trên code thật như vậy là tư duy chuẩn Senior!

</details>

---

## 7.2 10 Câu Hỏi Phỏng Vấn Kinh Điển (Giải thích bình dân + Câu trả lời 30 giây ăn điểm)

### Câu 1: Tại sao trong Java không được dùng `double` hoặc `float` cho tiền tệ? `new BigDecimal(0.1)` và `new BigDecimal("0.1")` khác nhau thế nào?
- **Hiểu bình dân:** Máy tính dùng hệ nhị phân nên số `0.1` bị lẻ vô hạn (như `1/3` trong hệ 10), dẫn tới `0.1 + 0.2 = 0.30000000000000004`. `new BigDecimal(0.1)` bê nguyên cái sai số nhị phân đó vào, còn `new BigDecimal("0.1")` đọc thẳng từng ký tự số thập phân.
- **Trả lời 30 giây ăn điểm:** *"Kiểu `float`/`double` tuân theo chuẩn IEEE 754 nhị phân nên không biểu diễn chính xác các phân số thập phân như `0.1`, gây sai số tích lũy khi tính tiền. Vì vậy em luôn dùng `BigDecimal` kết hợp rõ `scale` và `RoundingMode` (như `scale = 0, HALF_UP` cho VND). Khi khởi tạo phải dùng `new BigDecimal("0.1")` hoặc `BigDecimal.valueOf(0.1)`, tuyệt đối tránh `new BigDecimal(double)` vì nó mang nguyên sai số nhị phân vào trong `BigDecimal`."*

### Câu 2: Tại sao so sánh hai `BigDecimal` bằng `.equals()` lại nguy hiểm?
- **Hiểu bình dân:** Với kế toán, `75000` đồng và `75000.0` đồng là một; nhưng với `BigDecimal.equals()`, hai số này có số chữ số sau dấu phẩy (`scale`) khác nhau nên bị phán là **khác nhau**!
- **Trả lời 30 giây ăn điểm:** *"`BigDecimal.equals()` kiểm tra cả giá trị lẫn `scale`, nên `new BigDecimal("75000").equals(new BigDecimal("75000.0"))` trả về `false`. Để so sánh giá trị tiền tệ chính xác, em luôn dùng `a.compareTo(b) == 0` (hoặc `isEqualByComparingTo` trong AssertJ), và chuẩn hóa `scale` nhất quán trước khi lưu DB hay dùng làm key trong `Map`/`Set`."*

### Câu 3: Trong Microservices, tại sao bảng `showtime` không có khóa ngoại sang bảng `movie` mà lại lưu lặp `movie_title` và `poster_url`?
- **Hiểu bình dân:** Hai phòng ban giữ 2 cuốn sổ riêng (`movie_db` và `cinema_db`) nên không ghim khóa ngoại chéo được. Ghi sẵn tên phim và ảnh poster ngay lên bảng lịch chiếu để khách xem lịch siêu nhanh mà không phải chạy sang phòng bên cạnh hỏi 50 lần.
- **Trả lời 30 giây ăn điểm:** *"Theo nguyên tắc Database-per-Service, mỗi microservice sở hữu DB riêng nên không có Foreign Key xuyên DB; tính hợp lệ của `movieId` được xác thực ở application layer qua `MovieCatalogGateway` khi tạo suất. Việc lưu dư `movie_title` và `poster_url` là kỹ thuật Denormalization giúp API đọc lịch chiếu chỉ tốn 1 câu SQL, không phụ thuộc độ sẵn sàng của `movie-service`; trade-off là eventual consistency nếu phim đổi thông tin, có thể đồng bộ bất đồng bộ qua Kafka event."*

### Câu 4: Công thức kiểm tra hai khung giờ bị trùng nhau là gì? Tại sao dùng `<` và `>` thay vì `<=` và `>=`?
- **Hiểu bình dân:** Ngược lại của "suất cũ xong trước khi suất mới bắt đầu HOẶC suất cũ mở sau khi suất mới kết thúc". Dùng dấu không có `=` để hai suất nối đuôi vừa khít nhau (`14:00–16:00` và `16:00–18:00`) vẫn được phép xếp lịch.
- **Trả lời 30 giây ăn điểm:** *"Hai khoảng nửa mở `[start1, end1)` và `[start2, end2)` giao nhau khi và chỉ khi `start1 < end2 AND end1 > start2` (suy ra bằng luật De Morgan từ điều kiện không giao nhau). Công thức duy nhất này bao phủ cả 4 ca trùng (đầu, đuôi, bao trùm, lọt trong) và cho phép hai suất sát nhau (`end1 == start2`) hợp lệ nhờ dấu so sánh nghiêm ngặt."*

### Câu 5: Nếu 2 Admin cùng tạo suất chiếu trùng phòng vào đúng 1 mili-giây, `existsOverlapping()` có chống được trùng không? Xử lý triệt để thế nào?
- **Hiểu bình dân:** Cả hai cùng nhìn sổ thấy trống trước khi ai kịp ghi, nên cả hai cùng ghi thành công (Race Condition). Phải đặt "luật thép" ngay trong database để DB làm trọng tài cuối cùng.
- **Trả lời 30 giây ăn điểm:** *"Không! Dưới mức `READ COMMITTED`, `existsOverlapping()` rồi `INSERT` bị lỗi Race Condition (check-then-act) vì hai transaction không thấy dữ liệu chưa commit của nhau. Cách giải quyết triệt để nhất trên PostgreSQL là thêm constraint `EXCLUDE USING gist (hall_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&)` với `btree_gist`, rồi bắt `DataIntegrityViolationException` trả `409 Conflict`; hoặc khóa pessimistic `SELECT ... FOR UPDATE` trên dòng `hall` để tuần tự hóa thao tác theo từng phòng."*

### Câu 6: Phân biệt `Instant`, `LocalDate`, `LocalDateTime`, `ZonedDateTime`. Trong Database nên lưu kiểu gì?
- **Hiểu bình dân:** `Instant` là thời điểm tuyệt đối toàn cầu (UTC); `LocalDate` là tờ lịch không có giờ; `LocalDateTime` là giờ trên đồng hồ không ghi thành phố (rất dễ lệch múi giờ); `ZonedDateTime` là giờ có ghi rõ thành phố.
- **Trả lời 30 giây ăn điểm:** *"Mọi timestamp của sự kiện nên dùng `Instant` trong Java, `TIMESTAMPTZ` trong PostgreSQL và khóa `hibernate.jdbc.time_zone=UTC` để độc lập hoàn toàn với múi giờ máy chủ. `LocalDate` dùng cho ngày lịch thuần túy (như filter `?date=`), và `ZonedDateTime` với `ZoneId.of("Asia/Ho_Chi_Minh")` dùng ở biên ứng dụng để chuyển đổi qua lại với múi giờ người dùng."*

### Câu 7: Tại sao lọc lịch chiếu theo ngày Việt Nam nên đổi thành `[fromInclusive, toExclusive)` thay vì viết `WHERE DATE(start_time AT TIME ZONE 'Asia/Ho_Chi_Minh') = ?` trong SQL?
- **Hiểu bình dân:** Nếu bạn lấy cột đang đánh mục lục (index) bỏ vào máy xay (hàm SQL), mục lục mất tác dụng, DB phải lật từng trang từ đầu tới cuối để dò!
- **Trả lời 30 giây ăn điểm:** *"Áp dụng hàm lên cột `start_time` trong mệnh đề `WHERE` làm điều kiện mất tính SARGable, vô hiệu hóa B-Tree index (`idx_showtime_start_time`) và ép PostgreSQL thực hiện Sequential Scan. Đổi ngày sang cặp mốc UTC nửa khoảng `[startOfDay, nextStartOfDay)` ở tầng Java vừa xử lý chính xác múi giờ VN + ranh giới microsecond, vừa giữ nguyên cột `start_time` trần để tận dụng Index Range Scan."*

### Câu 8: JPA `Specification` dùng để làm gì? Tại sao trong `ShowtimeRepository.withFilters` lại phải kiểm tra `query.getResultType()` trước khi gọi `root.fetch`?
- **Hiểu bình dân:** `Specification` ghép điều kiện lọc linh hoạt như xếp Lego để không phải viết 8–64 hàm `findBy...`. Còn dòng check `ResultType` là để tránh làm Hibernate "nổi giận" khi dùng `FETCH JOIN` trong câu đếm `COUNT`.
- **Trả lời 30 giây ăn điểm:** *"JPA `Specification` (`JpaSpecificationExecutor`) xây dựng mệnh đề `WHERE` động type-safe theo Criteria API, tránh bùng nổ tổ hợp Derived Query khi có nhiều filter tùy chọn. Ta dùng `root.fetch("hall").fetch("cinema")` để tránh N+1 query khi map DTO, nhưng phải bỏ `fetch` (chỉ dùng `join` thường) khi `query.getResultType()` là `Long`/`long`, vì Hibernate cấm `JOIN FETCH` trong câu `SELECT COUNT(...)` sinh ra lúc phân trang."*

### Câu 9: `ApplicationRunner` khác gì `@PostConstruct`? Thế nào là một Idempotent Seeder?
- **Hiểu bình dân:** `@PostConstruct` chạy lúc quán mới lắp xong 1 cái máy (chưa chắc hệ thống điện/bảo vệ đã nối xong), còn `ApplicationRunner` chạy khi cả quán đã sẵn sàng 100%. Idempotent Seeder nghĩa là khởi động lại app 10 lần cũng chỉ có đúng 1 bộ dữ liệu, không bị nhân đôi.
- **Trả lời 30 giây ăn điểm:** *"`ApplicationRunner.run()` thực thi sau khi toàn bộ `ApplicationContext`, Flyway và AOP proxy (như `@Transactional`) đã khởi tạo hoàn tất — an toàn hơn `@PostConstruct` cho thao tác DB lúc boot. Seeder phải idempotent bằng cách kiểm tra điều kiện tồn tại trước (như `existsByStartTimeAfter(Instant.now())`) và bọc `@ConditionalOnProperty` để tắt được trong test/production, tránh tạo dữ liệu trùng khi restart hoặc scale nhiều pod."*

### Câu 10: Phân biệt `PUT` và `PATCH` trong REST API? Tại sao `PATCH /api/showtimes/{id}/hot?value=true` lại truyền rõ `value` thay vì toggle tự đảo?
- **Hiểu bình dân:** `PUT` là nộp lại nguyên tờ đơn mới; `PATCH` là sửa đúng 1 ô trên tờ đơn cũ. Truyền rõ `value=true` giống việc ra lệnh *"bật đèn lên"* (nhắc lại 2 lần đèn vẫn sáng) thay vì *"bấm công tắc đi"* (nhắc lại 2 lần đèn lại tắt mất!).
- **Trả lời 30 giây ăn điểm:** *"`PUT` thay thế toàn bộ resource (luôn idempotent), còn `PATCH` chỉ cập nhật một phần thuộc tính (như cờ `hot` của suất chiếu) giúp payload gọn nhẹ và rõ ngữ nghĩa. Bản thân `PATCH` không mặc định idempotent, nhưng bằng cách thiết kế truyền trạng thái đích tường minh (`?value=true/false`) thay vì thao tác toggle lật ngược (`!hot`), endpoint này trở nên idempotent và an toàn tuyệt đối khi client retry do lỗi mạng."*

---

> **Tổng kết Ngày 12:** Sau hôm nay, bạn không chỉ đọc hiểu từng dòng code của `cinema-service` mà đã bỏ túi **5 vũ khí lõi của một Backend Spring Boot 2 năm kinh nghiệm**: tính tiền chính xác với `BigDecimal`, chống trùng lịch chiếu + phòng chống Race Condition bằng PostgreSQL GiST, quản trị múi giờ quốc tế không phá B-Tree Index, lọc động sạch đẹp chống N+1 với JPA `Specification`, và thiết kế Seeder / REST `PATCH` chuẩn Idempotent!
