# NGÀY 13 — THỰC HÀNH (LAB): BẮT BỆNH HIBERNATE N+1, LAZY EXCEPTION, FLYWAY & `psql` THỰC CHIẾN

> **Thời lượng:** 2.5 – 3 tiếng (5 phút chuẩn bị + 4 bài Lab + 5 phút dọn dẹp).
> **Dành cho ai?** Dù bạn **0 kinh nghiệm Spring Boot / PostgreSQL**, bạn vẫn làm theo trơn tru từng bước mà không bị lạc — đồng thời rèn trọn kỹ năng debug thực chiến của Backend Developer 2 năm kinh nghiệm.
> **2 cách dùng tài liệu này:**
> - **Đọc tại văn phòng (không cần bật Docker):** Mọi thí nghiệm đều có sẵn **Expected Output** (log SQL, stacktrace, kết quả `psql` thật) + giải phẫu từng dòng — đọc thôi cũng hiểu 100%.
> - **Chạy ở nhà (Windows PowerShell / IntelliJ):** Gõ theo từng bước, cuối buổi chạy đúng 4 lệnh **Dọn dẹp** để repo `cinema-booking` sạch tinh như mới!

| Phần | Nội dung thực hành | Thời gian | Kỹ năng thực chiến đi làm |
|---|---|---|---|
| **Chuẩn bị** | Kiểm tra `git status`, chạy test bằng IntelliJ / `mvn-docker.ps1`, bật riêng container `postgres` (~50MB RAM) | 5 phút | Chạy test cô lập, không làm máy lag |
| **Lab 1** | Bật log SQL Hibernate 6 → tự tạo lỗi **N+1 Query** → diệt sạch xuống **1 câu `INNER JOIN`** + đếm query tự động | 45 phút | Soi log SQL thật, chặn N+1 bằng test CI |
| **Lab 2** | Kích nổ **`LazyInitializationException`** khi `open-in-view: false` → giải phẫu stacktrace & 3 cách sửa chuẩn | 30 phút | Không bao giờ bật bừa `open-in-view: true` |
| **Lab 3** | Viết `V3`, phá thử **Checksum `V1`**, và tạo **`CREATE INDEX CONCURRENTLY`** với file `.sql.conf` | 45 phút | Sửa DB an toàn, zero-downtime migration |
| **Lab 4** | Chui vào `psql` thật trên `cinema_db` & `booking_db` chạy **6 lệnh DBA** (`\dt`, `\d`, `\di+`, `EXPLAIN`, `pg_stat`) | 45 phút | Tự soi DB & đo SQL không cần GUI |
| **Dọn dẹp** | Hoàn tác 100% file thử nghiệm + **Bảng kiểm tra đầu ra Ngày 13** | 5 phút | Giữ repo Git sạch tuyệt đối |

---

# CHƯƠNG 1: Chuẩn bị trước khi làm Lab (5 phút)

> **Các file thật trong repo `D:\cinema-booking` dùng hôm nay:**
> `docker-compose.yml` · `scripts/mvn-docker.ps1` · `cinema-service/src/main/resources/application.yml` · `cinema-service/src/test/resources/application-test.yml` · `ShowtimeService.java` · `ShowtimeRepository.java` · `CinemaServiceIT.java`

## 1.1 Kiểm tra Git sạch 100% trước khi "phá thử"
**Tại sao?** Trong Lab 1–3 ta cố tình sửa code để nhìn tận mắt lỗi thật. Repo sạch ngay từ đầu giúp cuối buổi chỉ cần 1 lệnh `git checkout -- .` là khôi phục nguyên trạng, không sợ mất nhầm code cũ.
```powershell
cd D:\cinema-booking
git status
```
**Expected Output:**
```text
On branch main
nothing to commit, working tree clean
```
> Nếu thấy file sửa dở từ hôm trước, hãy `git stash` hoặc commit lại trước khi bắt đầu Lab nhé.

## 1.2 Chọn 1 trong 2 cách chạy Test cho `cinema-service`
Trong `cinema-service` có 2 loại test khác hẳn nhau (người mới rất hay nhầm!):
1. **Unit Test (`*Test.java`)** — vd `SeatPricingAndShowtimeServiceTest.java`: dùng **Mockito** giả lập DB, chạy 1 giây, **không dùng PostgreSQL/Hibernate thật** → không thấy câu SQL.
2. **Integration Test (`*IT.java`)** — vd `CinemaServiceIT.java`: gắn `@SpringBootTest` + `@Testcontainers`. Mỗi lần chạy, nó tự bật 1 container `postgres:16-alpine` trắng tinh → chạy Flyway `V1`, `V2` → `ShowtimeSeeder` bơm **112 suất chiếu** (7 ngày × 4 phòng × 4 khung giờ) → gọi API thật bằng `MockMvc` → xong tự hủy container!

Ta dùng **`CinemaServiceIT`** cho Lab 1–3 vì nó chạy **PostgreSQL + Flyway + Hibernate thật 100%** mà không hề làm bẩn DB của bạn!
- **Cách A — Chạy trong IntelliJ IDEA (nhanh & dễ đọc log nhất nếu máy có JDK 21):**
  1. Bật **Docker Desktop** (chờ biểu tượng cá voi hết xoay).
  2. Mở `cinema-service/src/test/java/com/cinema/cinema/CinemaServiceIT.java`, bấm nút **▶ xanh** cạnh `seededCinemasHallsAndShowtimesAreServedPublicly()`.
- **Cách B — Không cần cài JDK/Maven trên Windows (dùng `scripts/mvn-docker.ps1`):**
  ```powershell
  ./scripts/mvn-docker.ps1 `
    -Modules cinema-service `
    -Goals "verify -Dit.test=CinemaServiceIT#seededCinemasHallsAndShowtimesAreServedPublicly -Dtest=none -DfailIfNoTests=false"
  ```

**Giải phẫu từng tham số cho người 0 kinh nghiệm:**
| Tham số | Ý nghĩa thực sự |
|---|---|
| `-Modules cinema-service` | Chỉ build/test `cinema-service` (script tự kèm `-am` để build luôn `common-lib`, `grpc-api`, `movie-service` stubs). |
| `verify` | Pha chạy `maven-failsafe-plugin` trong `pom.xml` (chuyên chạy `*IT.java`; nếu gõ `test` nó sẽ bỏ qua `CinemaServiceIT`!). |
| `-Dit.test=CinemaServiceIT#...` | Chỉ chạy đúng **1 hàm test** cho nhanh (chạy cả suite lâu gấp 3 lần). |
| `-Dtest=none` | Bỏ qua Unit Test (`*Test.java`) ở các module phụ thuộc. |
| `-DfailIfNoTests=false` | Module phụ thuộc như `common-lib` không có `CinemaServiceIT` → bảo Maven bỏ qua, đừng báo lỗi. |

> *Bí mật của `mvn-docker.ps1`:* Script tự mount `//var/run/docker.sock` và đặt `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal` để Testcontainers bên trong container Maven gọi ngược ra Docker Desktop trên Windows. Lần đầu tải thư viện vào volume `cinema-m2` mất 1–2 phút; các lần sau chỉ ~25 giây!

## 1.3 Bật duy nhất 1 container `postgres` (~50MB RAM) cho Lab 4
Không cần bật cả 12 container (tốn 4–5GB RAM) — chỉ bật riêng PostgreSQL:
```powershell
docker compose up -d postgres
docker compose ps postgres
```
*(Giải thích: `up` = tạo & khởi động; `-d` = detached chạy nền để trả lại PowerShell; `postgres` = tên service trong `docker-compose.yml`.)*

**Expected Output:**
```text
NAME                IMAGE                COMMAND                  SERVICE    STATUS                    PORTS
cinema-postgres-1   postgres:16-alpine   "docker-entrypoint.s…"   postgres   Up 12 seconds (healthy)   0.0.0.0:5432->5432/tcp
```
> **Cần nhìn gì?** Container `cinema-postgres-1` (do dòng 5 `docker-compose.yml` đặt `name: cinema`) có status `(healthy)`. Lúc tạo mới lần đầu, `infra/postgres/init.sql` đã tự tạo sẵn 5 DB (`cinema_db`, `booking_db`, `movie_db`, `payment_db`, `keycloak_db`) cùng user riêng cho từng service!

---

# CHƯƠNG 2: Lab 1 — "Bắt tận tay" lỗi N+1 Query & Diệt sạch xuống 1 câu SQL

## Bối cảnh thật trong `cinema-service`
Mối quan hệ giữa 3 `@Entity` trong `cinema-service/src/main/java/com/cinema/cinema/domain/`:
```text
Showtime  ──(@ManyToOne LAZY)──▶  Hall  ──(@ManyToOne LAZY)──▶  Cinema
(showtime)                       (hall)                         (cinema)
```
Khi khách mở lịch chiếu (`GET /api/showtimes?date=2026-12-22`), `ShowtimeDto.from(showtime)` (`ShowtimeDto.java:22-24`) đọc xuyên qua cả 2 quan hệ:
```java
var hall = showtime.getHall();      // cần "Phòng 1 - IMAX"
var cinema = hall.getCinema();      // cần "CGV Vincom Bà Triệu"
```
Nếu câu SQL tải `Showtime` không `JOIN FETCH` sẵn `hall` và `cinema`, mỗi khi gặp 1 `hall` hay `cinema` chưa load, Hibernate buộc phải bắn thêm 1 câu `SELECT` riêng xuống DB!

## Bước 1A: Bật log SQL thật của Hibernate 6 (Spring Boot 3.4.1)
Mở `cinema-service/src/test/resources/application-test.yml` và **thêm đoạn sau vào cuối file**:
```yaml
spring:
  jpa:
    show-sql: true
    properties:
      hibernate:
        format_sql: true
        generate_statistics: true

logging:
  structured:
    format:
      console: ""
  level:
    org.hibernate.SQL: DEBUG
    org.hibernate.orm.jdbc.bind: TRACE
```
**Vì sao từng dòng này cực đắt giá?**
1. **`logging.structured.format.console: ""`** *(Lưu ý riêng của repo!)*: `application.yml` (dòng 81–84) đang bật log JSON chuẩn ECS (`console: ecs`) cho Grafana Loki. Tắt tạm ở profile `test` để log SQL hiện dạng text đẹp mắt thay vì 1 dòng JSON dài ngoằng!
2. **`show-sql: true` + `format_sql: true`**: In câu SQL xuống dòng, thụt lề dễ đọc.
3. **`org.hibernate.orm.jdbc.bind: TRACE`** *(Cảnh báo Hibernate 6!)*: SQL của Hibernate chỉ in dấu `?` (`where h1_0.id=?`). Muốn thấy giá trị thật gắn vào `?`, **Hibernate 6** (Spring Boot 3.x) dùng package mới `org.hibernate.orm.jdbc.bind` — *nhiều bài viết cũ trên mạng ghi `org.hibernate.type.descriptor.sql.BasicBinder` (Hibernate 5), dán vào đây sẽ im re không in tham số!*
4. **`generate_statistics: true`**: Cuối mỗi session, Hibernate in bảng tổng kết số lượng câu SQL đã bắn.

## Bước 1B: Giả lập lỗi N+1 trong `ShowtimeService.java` & xem Log thảm họa
Mở `cinema-service/src/main/java/com/cinema/cinema/application/ShowtimeService.java` (dòng 55–61).
Tạm sửa đoạn gọi `ShowtimeRepository.withFilters(...)` thành `findAll` thô (không `JOIN FETCH`):
```java
        // TẠM SỬA ĐỂ TÁI HIỆN N+1 (gốc đang dùng ShowtimeRepository.withFilters(...))
        return showtimeRepository
                .findAll(Sort.by(Sort.Direction.ASC, "startTime", "id"))
                .stream()
                .map(ShowtimeDto::from)
                .toList();
```
Chạy test `seededCinemasHallsAndShowtimesAreServedPublicly` (IntelliJ hoặc `mvn-docker.ps1`).

**Expected Output — "Cú giật mình" khi thấy Log SQL N+1 thật:**
```sql
-- ❌ SQL #1: Chỉ lấy bảng showtime (112 dòng), CHƯA CÓ hall và cinema!
Hibernate:
    select s1_0.id, s1_0.base_price, s1_0.created_at, s1_0.end_time, s1_0.hall_id,
           s1_0.hot, s1_0.movie_id, s1_0.movie_title, s1_0.poster_url, s1_0.start_time
    from showtime s1_0
    order by s1_0.start_time, s1_0.id

-- ❌ SQL #2: Gặp suất chiếu ở hall_id=1 -> ShowtimeDto.from gọi hall.getCinema() -> SELECT hall!
Hibernate:
    select h1_0.id, h1_0.cinema_id, h1_0.cols, h1_0.name, h1_0.rows
    from hall h1_0 where h1_0.id=?
TRACE o.h.orm.jdbc.bind : binding parameter (1:BIGINT) <- [1]

-- ❌ SQL #3: Cần cinema.getName() -> bắn tiếp SELECT cinema!
Hibernate:
    select c1_0.id, c1_0.address, c1_0.city, c1_0.name
    from cinema c1_0 where c1_0.id=?
TRACE o.h.orm.jdbc.bind : binding parameter (1:BIGINT) <- [1]

-- ❌ SQL #4, #5, #6, #7: Lặp lại cho hall #2, hall #3, cinema #2, hall #4!
Hibernate: select ... from hall h1_0 where h1_0.id=?     -- binding <- [2]
Hibernate: select ... from hall h1_0 where h1_0.id=?     -- binding <- [3]
Hibernate: select ... from cinema c1_0 where c1_0.id=?   -- binding <- [2]
Hibernate: select ... from hall h1_0 where h1_0.id=?     -- binding <- [4]
```
```text
INFO o.h.e.i.StatisticalLoggingSessionEventListener : Session Metrics {
    7 JDBC statements have been executed in 4120300 nanoseconds;
}
```
**Tại sao chỉ có 7 câu (1 + 4 hall + 2 cinema) thay vì 1 + 112 câu?**
- Nhờ **First-Level Cache (Persistence Context)** trong cùng transaction: khi gặp suất chiếu thứ 2 ở `hall #1`, Hibernate lấy từ RAM luôn.
- **Nhưng lên Production:** Chuỗi rạp có **80 rạp × 8 phòng = 640 phòng** → **1 người tải lịch chiếu = 1 + 640 + 80 = 721 câu SQL**! Chỉ cần 100 khách mở app tối thứ 7 = **72.100 câu SQL** → sập sạch HikariCP Connection Pool!

## Bước 1C: Đổi lại `ShowtimeRepository.withFilters` (`root.fetch`) → còn đúng 1 câu SQL!
Hoàn tác đúng file `ShowtimeService.java` (giữ `application-test.yml` còn bật log) rồi chạy lại test:
```powershell
git checkout -- cinema-service/src/main/java/com/cinema/cinema/application/ShowtimeService.java
```
**Expected Output — Sau khi sửa: CHỈ ĐÚNG 1 CÂU `INNER JOIN`:**
```sql
-- ✅ DUY NHẤT 1 CÂU SQL! Lấy trọn Showtime + Hall + Cinema trong 1 round-trip!
Hibernate:
    select s1_0.id, s1_0.base_price, s1_0.created_at, s1_0.end_time,
           h1_0.id, c1_0.id, c1_0.address, c1_0.city, c1_0.name,
           h1_0.cols, h1_0.name, h1_0.rows,
           s1_0.hot, s1_0.movie_id, s1_0.movie_title, s1_0.poster_url, s1_0.start_time
    from showtime s1_0
    join hall h1_0 on h1_0.id=s1_0.hall_id
    join cinema c1_0 on c1_0.id=h1_0.cinema_id
    where s1_0.start_time>=? and s1_0.start_time<?
    order by s1_0.start_time, s1_0.id
TRACE o.h.orm.jdbc.bind : binding parameter (1:TIMESTAMP_UTC) <- [2026-12-21T17:00:00Z]
TRACE o.h.orm.jdbc.bind : binding parameter (2:TIMESTAMP_UTC) <- [2026-12-22T17:00:00Z]
```
```text
INFO o.h.e.i.StatisticalLoggingSessionEventListener : Session Metrics {
    1 JDBC statements have been executed in 1180500 nanoseconds;
}
```
> **2 chi tiết Senior nên để ý:**
> 1. `2026-12-22 00:00` giờ VN (`UTC+7`) tự đổi chuẩn sang `2026-12-21T17:00:00Z` nhờ `hibernate.jdbc.time_zone: UTC`.
> 2. Trong `ShowtimeRepository.java:36-42`, lệnh `if (Long.class != query.getResultType() && long.class != query.getResultType())` chỉ gọi `root.fetch(...)` khi không phải câu `SELECT COUNT(*)` phân trang (vì `COUNT` + `JOIN FETCH` sẽ làm Hibernate báo `QueryException`!).

## Bước 1D: Đếm query tự động trong JUnit Test (chặn N+1 trên CI!)
Để CI tự báo đỏ nếu đồng nghiệp lỡ xóa `root.fetch`, Senior dùng **`Statistics.getPrepareStatementCount()`** (bật `hibernate.generate_statistics: true` trong `application-test.yml`). Dán thử test này vào `CinemaServiceIT.java`:
```java
@Autowired private jakarta.persistence.EntityManagerFactory entityManagerFactory;
@Autowired private ShowtimeService showtimeService;

@Test
void searchExecutesExactlyOneSqlQuery() {
    var sf = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class);
    var stats = sf.getStatistics();
    stats.clear(); // Reset bộ đếm về 0 trước khi gọi hàm cần đo

    var results = showtimeService.search(null, null, LocalDate.now(ShowtimeService.VIETNAM_ZONE));

    assertThat(results).hasSizeGreaterThanOrEqualTo(4);
    assertThat(stats.getPrepareStatementCount())
            .as("search() chỉ được chạy đúng 1 câu SQL JOIN FETCH, cấm N+1!")
            .isEqualTo(1L);
}
```
- Code chuẩn → `getPrepareStatementCount() == 1L` → **Test XANH!**
- Mất `JOIN FETCH` → **Test ĐỎ ngay trên CI:** `Expecting actual: 7L to be equal to: 1L`.

**Hoàn tác cuối Lab 1:**
```powershell
git checkout -- cinema-service/src/test/resources/application-test.yml cinema-service/src/test/java/com/cinema/cinema/CinemaServiceIT.java
```

---

# CHƯƠNG 3: Lab 2 — Chứng kiến `LazyInitializationException` khi `open-in-view: false`

## Tại sao `cinema-service/src/main/resources/application.yml` (dòng 17) đặt `open-in-view: false`?
- **Mặc định Spring Boot là `true` (OSIV — Open Session In View):** giống như giữ nguyên cuộc gọi với thủ kho (DB Connection) cả lúc đang đóng gói đơn ở tầng Controller (render JSON) → chiếm giữ connection HikariCP vô ích và che giấu lỗi N+1!
- **Khi đặt `open-in-view: false` (chuẩn Production):** Hibernate Session **đóng ngay lập tức khi hàm `@Transactional` ở Service kết thúc**. Ai cố đọc field `LAZY` ở ngoài transaction sẽ bị "bắt quả tang" ngay bằng `LazyInitializationException`!

## Bước 2A: Tự tay kích nổ lỗi
Mở `ShowtimeService.java` (dòng 47–62): **tạm comment `@Transactional(readOnly = true)`** ở dòng 47, và **tạm đổi dòng 55–58** sang `showtimeRepository.findAll()` (không `JOIN FETCH`):
```java
    // @Transactional(readOnly = true)   // <-- TẠM TẮT ĐỂ THÍ NGHIỆM LAB 2
    public List<ShowtimeDto> search(Long movieId, Long cinemaId, LocalDate date) {
        // ... (giữ nguyên các dòng tính fromInclusive, toExclusive ở dòng 49-54)
        return showtimeRepository
                .findAll()               // <-- Chỉ lấy showtime, đóng Session ngay khi trả về!
                .stream()
                .map(ShowtimeDto::from)  // <-- Dòng 60: gọi ở NGOÀI Session -> NỔ!
                .toList();
    }
```
**Luồng xảy ra từng mili-giây khi bạn chạy `seededCinemasHallsAndShowtimesAreServedPublicly`:**
```text
1. Controller gọi ShowtimeService.search(...)          [KHÔNG có @Transactional!]
2. search() gọi showtimeRepository.findAll()           [SimpleJpaRepository tự mở TX ngắn]
   ├─► SELECT * FROM showtime                          [chỉ lấy cột hall_id = 1]
   ├─► Hibernate gắn "hình nộm" Proxy Hall#1 vào showtime.hall
   └─► findAll() xong ──▶ ĐÓNG TX & ĐÓNG HIBERNATE SESSION!
3. search() chạy .map(ShowtimeDto::from)               [ĐANG Ở NGOÀI SESSION!]
   ├─► ShowtimeDto.java:23  var hall = showtime.getHall();   [OK — mới cầm vỏ hình nộm]
   └─► ShowtimeDto.java:24  var cinema = hall.getCinema();   [Hình nộm đòi gọi DB -> 💥 NỔ!]
```

## Bước 2B: Giải phẫu từng dòng Stacktrace thật (Expected Output)
API trả `500 Internal Server Error` và console in ra lỗi kinh điển nhất thế giới Spring JPA:
```text
org.hibernate.LazyInitializationException: could not initialize proxy [com.cinema.cinema.domain.Hall#1] - no Session
    at org.hibernate.proxy.AbstractLazyInitializer.initialize(AbstractLazyInitializer.java:165)
    at org.hibernate.proxy.AbstractLazyInitializer.getImplementation(AbstractLazyInitializer.java:314)
    at org.hibernate.proxy.pojo.bytebuddy.ByteBuddyInterceptor.intercept(ByteBuddyInterceptor.java:44)
    at com.cinema.cinema.domain.Hall$HibernateProxy$x8K2mP1a.getCinema(Unknown Source)
    at com.cinema.cinema.api.ShowtimeDto.from(ShowtimeDto.java:24)
    at com.cinema.cinema.application.ShowtimeService.lambda$search$0(ShowtimeService.java:60)
```
**Đọc ngược từ dưới lên trên — 30 giây là bắt trúng bệnh:**
1. **`ShowtimeService.java:60` → `ShowtimeDto.java:24`**: Thủ phạm là lệnh `hall.getCinema()` chạy ngoài transaction.
2. **`Hall$HibernateProxy$...`**: `hall` chưa phải object thật mà là lớp giả (Proxy) do ByteBuddy tạo ra, mới chứa mỗi `id = 1`.
3. **`could not initialize proxy [com.cinema.cinema.domain.Hall#1] - no Session`**: Proxy muốn bắn `SELECT * FROM hall WHERE id = 1` để nạp dữ liệu nhưng Session đã đóng rồi!

## Bước 2C: 3 Cách Sửa Chuẩn Production (và 2 "bẫy" tuyệt đối tránh!)
- ❌ **Bẫy cần tránh:** Bật lại `open-in-view: true` (che bệnh, làm cạn Connection Pool) hoặc đổi sang `@ManyToOne(fetch = FetchType.EAGER)` (ép load `Hall` ở mọi câu query kể cả khi không cần!).
- ✅ **Cách 1 (Chuẩn số 1 — đang dùng trong repo):** Giữ `LAZY`, dùng **`JOIN FETCH`** (`ShowtimeRepository.withFilters` / `findByIdWithHallAndCinema` / `@EntityGraph`) để nạp đủ dữ liệu trong **1 câu SQL**, rồi map sang `ShowtimeDto` ngay trong `@Transactional(readOnly = true)`.
- ✅ **Cách 2 (Tối ưu RAM cho màn hình đọc):** Dùng **DTO Projection** (`SELECT new com.cinema.cinema.api.ShowtimeDto(...)`) — Hibernate đổ thẳng kết quả SQL vào Java `record`, không tạo Entity hay Proxy!
- ✅ **Cách 3 (Nguyên tắc kiến trúc):** **Không bao giờ trả `@Entity` từ Service ra Controller!** Luôn convert sang DTO bên trong `@Transactional` của Service để Jackson ở Controller không bao giờ chạm vào Hibernate Proxy.

**Hoàn tác cuối Lab 2:**
```powershell
git checkout -- cinema-service/src/main/java/com/cinema/cinema/application/ShowtimeService.java
```

---

# CHƯƠNG 4: Lab 3 — Viết Migration `V3` Flyway & "Phá thử" Checksum để nhớ cả đời

Trong `cinema-service/src/main/resources/db/migration/` hiện có `V1__init.sql` (tạo 4 bảng + 5 index) và `V2__seed.sql` (seed 2 rạp, 4 phòng, 300 ghế). `application.yml` cấu hình `spring.jpa.hibernate.ddl-auto: validate` + `spring.flyway.enabled: true`: **Flyway luôn chạy trước để sửa DB, sau đó Hibernate `validate` kiểm tra `@Entity` khớp schema.**

## Bước 3A: Tạo file migration `V3__add_showtime_status_index.sql`
Giả sử nghiệp vụ cần thêm cột `status` (`'SCHEDULED'` / `'CANCELLED'`) cho bảng `showtime` kèm index tìm theo `(status, start_time)`.

Tạo file (nhớ quy ước **HAI dấu gạch dưới `__`** sau `V3`!):
`D:\cinema-booking\cinema-service\src\main\resources\db\migration\V3__add_showtime_status_index.sql`
```sql
-- PostgreSQL 11+: ADD COLUMN NOT NULL DEFAULT chạy tức thì O(1), không rewrite bảng!
ALTER TABLE showtime
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED';

CREATE INDEX idx_showtime_status_start
    ON showtime (status, start_time);
```
Chạy `CinemaServiceIT` (IntelliJ hoặc `mvn-docker.ps1`). **Expected Output:**
```text
INFO o.f.c.i.command.DbValidate : Successfully validated 3 migrations (execution time 00:00.015s)
INFO o.f.c.i.command.DbMigrate  : Current version of schema "public": << Empty Schema >>
INFO o.f.c.i.command.DbMigrate  : Migrating schema "public" to version "1 - init"
INFO o.f.c.i.command.DbMigrate  : Migrating schema "public" to version "2 - seed"
INFO o.f.c.i.command.DbMigrate  : Migrating schema "public" to version "3 - add showtime status index"
INFO o.f.c.i.command.DbMigrate  : Successfully applied 3 migrations to schema "public", now at version v3 (00:00.072s)
```
> **Điểm sướng nhất của Testcontainers:** Nó tự tạo container Postgres sạch → chạy `V1 → V2 → V3` → test xanh → tự xóa container — **DB `cinema_db` thật của bạn sạch bong 100%!** Và dù chưa thêm field `status` vào `Showtime.java`, `ddl-auto: validate` vẫn XANH vì nó cho phép DB có thêm cột mới (phục vụ Zero-downtime deployment: migrate DB trước, deploy code mới sau!).

## Bước 3B: Phá thử Checksum của `V1__init.sql` để nhớ cả đời!
**Lưu ý tinh tế:** Vì `CinemaServiceIT` dựng DB trắng tinh mỗi lần chạy, sửa `V1__init.sql` sẽ không nổ lỗi checksum trên DB trắng! Lỗi chỉ nổ khi DB **đã từng chạy `V1` trước đó** (có dòng `version = '1'` trong bảng `flyway_schema_history`).

**2 cách tự tái hiện tận mắt:**
- **Cách 1 (trên `cinema_db` thật nếu đã chạy `cinema-service` 1 lần):** Thêm đúng **1 dấu cách** vào cuối file `V1__init.sql`, rồi khởi động lại `cinema-service`!
- **Cách 2 (mất 10 giây ngay trong `CinemaServiceIT`):** Dán tạm test này rồi chạy riêng hàm này (nhớ hoàn tác sau khi xem lỗi):
  ```java
  @Autowired private org.flywaydb.core.Flyway flyway;
  @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

  @Test
  void modifyingAppliedMigrationCausesChecksumMismatch() {
      // Giả lập file V1__init.sql bị ai đó thêm 1 dấu cách sau khi đã chạy lên DB
      jdbcTemplate.update("UPDATE flyway_schema_history SET checksum = 999999 WHERE version = '1'");
      flyway.validate(); // 💥 Nổ FlywayValidateException ngay lập tức!
  }
  ```
**Expected Output — Lỗi Flyway kinh điển khiến bao Junior toát mồ hôi:**
```text
org.flywaydb.core.api.exception.FlywayValidateException: Validate failed: Migrations have failed validation
Migration checksum mismatch for migration version 1
-> Applied to database : 999999
-> Resolved locally    : -1629481024
Either revert the changes to the migration, or run repair to update the schema history.
```
> **Quy tắc vàng bất di bất dịch:** Flyway tính mã băm **CRC32** cho từng file migration. Chỉ lệch **1 dấu cách**, mã băm đổi khác → Flyway **chặn khởi động app** để ngăn lệch schema giữa Dev / Staging / Prod!
> **Không bao giờ sửa file `V1`, `V2` đã chạy** — muốn sửa gì hãy viết file mới (`V3`, `V4`...). Lỡ sửa nhầm thì `git checkout -- ...` hoàn tác ngay!

## Bước 3C: `CREATE INDEX CONCURRENTLY` & file `.sql.conf` trong Flyway
**Nỗi đau Production:** `CREATE INDEX` bình thường giữ `SHARE LOCK` trên bảng → **chặn đứng mọi `INSERT`/`UPDATE`/`DELETE`** suốt nhiều phút xây index trên bảng triệu dòng! PostgreSQL giải quyết bằng `CREATE INDEX CONCURRENTLY` (xây ngầm, **Zero-downtime**).

Nhưng nếu bạn tạo file `V4__idx_showtime_hot_concurrently.sql` chứa `CREATE INDEX CONCURRENTLY ...` rồi chạy `CinemaServiceIT`, sẽ **nổ lỗi ngay**:
```text
SQL State : 25001
Message   : ERROR: CREATE INDEX CONCURRENTLY cannot run inside a transaction block
```
**Tại sao?** Mặc định Flyway bọc mỗi file `.sql` trong `BEGIN ... COMMIT`, còn PostgreSQL **cấm tuyệt đối** chạy `CONCURRENTLY` bên trong transaction!

**Cách sửa chuẩn của Flyway 10 (có sẵn trong Spring Boot 3.4.1):** Tạo cặp 2 file **cùng tên** trong `cinema-service/src/main/resources/db/migration/`:
1. `V4__idx_showtime_hot_concurrently.sql`:
   ```sql
   -- Non-transactional: CHỈ đặt đúng 1 lệnh CREATE INDEX CONCURRENTLY trong file này!
   CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_showtime_hot_start
       ON showtime (start_time)
       WHERE hot = TRUE;
   ```
2. `V4__idx_showtime_hot_concurrently.sql.conf`:
   ```properties
   executeInTransaction=false
   ```
Chạy lại `CinemaServiceIT` → **Expected Output: XANH LÈ!**
```text
INFO o.f.c.i.command.DbMigrate : Migrating schema "public" to version "4 - idx showtime hot concurrently" [non-transactional]
INFO o.f.c.i.command.DbMigrate : Successfully applied 4 migrations to schema "public", now at version v4
```
> **Mẹo Senior:** Không bao giờ gộp `ALTER TABLE` (`V3`) chung file với `CREATE INDEX CONCURRENTLY` (`V4`)! Khi tắt transaction (`executeInTransaction=false`), nếu lỗi giữa chừng PostgreSQL không tự rollback, nên mỗi file chỉ chứa đúng 1 lệnh `CONCURRENTLY`.

---

# CHƯƠNG 5: Lab 4 — Chui vào `psql` thật trên `cinema_db` & `booking_db` chạy 6 lệnh DBA

Đi làm thực tế trên Staging/Production, bạn thường chỉ có màn hình terminal đen với `psql` (không có DBeaver/pgAdmin). Với container `postgres` đang chạy (mục 1.3), gõ trên PowerShell:
```powershell
docker compose exec postgres psql -U cinema -d cinema_db
```
*(Giải thích: `exec postgres` = chui vào container `cinema-postgres-1`; `-U cinema` = user sở hữu `cinema_db` trong `infra/postgres/init.sql`; `-d cinema_db` = database mục tiêu.)*

> **Lưu ý quan trọng nếu `psql` báo `Did not find any relations.`:**
> Nếu bạn mới chỉ bật `postgres` và **chưa bao giờ** bật `cinema-service` / `booking-service` với volume này, DB đã tồn tại nhưng chưa có bảng (vì Flyway chỉ chạy lúc service khởi động!).
> - **Cách tạo bảng thật 1 lần:** Mở PowerShell khác chạy `docker compose up -d redis kafka movie-service cinema-service booking-service` (hoặc chạy app từ IntelliJ), chờ 30 giây cho Flyway + Seeder chạy xong, rồi `docker compose stop movie-service cinema-service booking-service redis kafka` để giải phóng RAM (dữ liệu nằm an toàn trong volume `pg-data`).
> - **Đọc tại văn phòng không cần Docker?** Xem thẳng 6 **Expected Output** thật dưới đây là hiểu 100%!

## Lệnh #1: `\dt` — Liệt kê toàn bộ bảng trong `cinema_db`
```text
cinema_db=> \dt
                  List of relations
 Schema |         Name          | Type  | Owner
--------+-----------------------+-------+--------
 public | cinema                | table | cinema
 public | flyway_schema_history | table | cinema
 public | hall                  | table | cinema
 public | seat                  | table | cinema
 public | showtime              | table | cinema
(5 rows)
```
> Thấy `flyway_schema_history` cạnh 4 bảng nghiệp vụ là biết ngay DB được quản lý bằng Flyway.

## Lệnh #2: `\d showtime` — "X-quang" cột, kiểu dữ liệu, Index & Khóa ngoại
```text
cinema_db=> \d showtime
                                           Table "public.showtime"
   Column    |           Type           | Collation | Nullable |               Default
-------------+--------------------------+-----------+----------+--------------------------------------
 id          | bigint                   |           | not null | nextval('showtime_id_seq'::regclass)
 movie_id    | bigint                   |           | not null |
 movie_title | character varying(255)   |           | not null |
 poster_url  | character varying(500)   |           | not null |
 hall_id     | bigint                   |           | not null |
 start_time  | timestamp with time zone |           | not null |
 end_time    | timestamp with time zone |           | not null |
 base_price  | numeric(12,0)            |           | not null |
 hot         | boolean                  |           | not null | false
 created_at  | timestamp with time zone |           | not null | now()
Indexes:
    "showtime_pkey" PRIMARY KEY, btree (id)
    "idx_showtime_hall_window" btree (hall_id, start_time, end_time)
    "idx_showtime_movie_start" btree (movie_id, start_time)
    "idx_showtime_start_time" btree (start_time)
Foreign-key constraints:
    "showtime_hall_id_fkey" FOREIGN KEY (hall_id) REFERENCES hall(id) ON DELETE RESTRICT
```
> Soi nhanh: `base_price` dùng `numeric(12,0)` (không dùng `float` cho tiền!), `Indexes:` xác nhận đủ 3 index tìm kiếm, và `ON DELETE RESTRICT` chống xóa nhầm phòng đang có suất chiếu.

## Lệnh #3: `\di+` — Kiểm tra dung lượng thật của mọi Index
```text
cinema_db=> \di+
                                            List of relations
 Schema |           Name            | Type  | Owner  |         Table         | Persistence | Size
--------+---------------------------+-------+--------+-----------------------+-------------+-------
 public | cinema_pkey               | index | cinema | cinema                | permanent   | 16 kB
 public | flyway_schema_history_pk  | index | cinema | flyway_schema_history | permanent   | 16 kB
 public | hall_pkey                 | index | cinema | hall                  | permanent   | 16 kB
 public | idx_hall_cinema_id        | index | cinema | hall                  | permanent   | 16 kB
 public | idx_seat_hall_id          | index | cinema | seat                  | permanent   | 16 kB
 public | idx_showtime_hall_window  | index | cinema | showtime              | permanent   | 16 kB
 public | idx_showtime_movie_start  | index | cinema | showtime              | permanent   | 16 kB
 public | idx_showtime_start_time   | index | cinema | showtime              | permanent   | 16 kB
 public | seat_pkey                 | index | cinema | seat                  | permanent   | 16 kB
 public | showtime_pkey             | index | cinema | showtime              | permanent   | 16 kB
 public | uq_hall_cinema_name       | index | cinema | hall                  | permanent   | 16 kB
 public | uq_seat_hall_code         | index | cinema | seat                  | permanent   | 32 kB
(12 rows)
```
> Trên Production bảng chục triệu dòng, `\di+` giúp bạn phát hiện ngay index "béo phì" hàng GB (bloat) đang ngốn RAM `shared_buffers`!

## Lệnh #4: Soi sổ cái `flyway_schema_history`
```sql
SELECT installed_rank, version, description, script, checksum, execution_time, success
FROM flyway_schema_history
ORDER BY installed_rank;
```
**Expected Output:**
```text
 installed_rank | version | description |    script    |  checksum   | execution_time | success
----------------+---------+-------------+--------------+-------------+----------------+---------
              1 | 1       | init        | V1__init.sql | -1629481024 |             38 | t
              2 | 2       | seed        | V2__seed.sql |   847192305 |             24 | t
(2 rows)
```
> **4 cột DBA soi đầu tiên khi deploy lỗi:** `version`/`script` (DB đang ở bản nào), `checksum` (mã CRC32 ở Lab 3B!), `execution_time` (ms), và `success` (`f` nghĩa là migration gãy giữa chừng đang chặn app khởi động!).

## Lệnh #5: Chạy `EXPLAIN (ANALYZE, BUFFERS)` trên câu SQL thật của `ShowtimeRepository`
```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT s.id, s.movie_title, h.name AS hall_name, c.name AS cinema_name, s.start_time
FROM showtime s
JOIN hall h ON h.id = s.hall_id
JOIN cinema c ON c.id = h.cinema_id
WHERE s.start_time >= now() AND s.start_time < now() + interval '1 day'
ORDER BY s.start_time, s.id;
```
**Expected Output (PostgreSQL 16 trên 112 dòng showtime mẫu):**
```text
Sort  (cost=11.18..11.22 rows=16 width=78) (actual time=0.148..0.151 rows=16 loops=1)
  Sort Key: s.start_time, s.id
  Sort Method: quicksort  Memory: 26kB
  Buffers: shared hit=5
  ->  Hash Join  (cost=2.14..10.86 rows=16 width=78) (actual time=0.072..0.121 rows=16 loops=1)
        Hash Cond: (s.hall_id = h.id)
        Buffers: shared hit=5
        ->  Seq Scan on showtime s  (cost=0.00..8.68 rows=16 width=52) (actual time=0.015..0.056 rows=16 loops=1)
              Filter: ((start_time >= now()) AND (start_time < (now() + '1 day'::interval)))
              Rows Removed by Filter: 96
              Buffers: shared hit=3
        ->  Hash  (cost=2.09..2.09 rows=4 width=34) (actual time=0.036..0.038 rows=4 loops=1)
              Buckets: 1024  Batches: 1  Memory Usage: 9kB
              Buffers: shared hit=2
              ->  Hash Join  (cost=1.05..2.09 rows=4 width=34) (actual time=0.022..0.030 rows=4 loops=1)
                    Hash Cond: (h.cinema_id = c.id)
                    Buffers: shared hit=2
                    ->  Seq Scan on hall h  (cost=0.00..1.04 rows=4 width=20) (actual time=0.006..0.007 rows=4 loops=1)
                    ->  Hash  (cost=1.02..1.02 rows=2 width=22) (actual time=0.008..0.009 rows=2 loops=1)
                          ->  Seq Scan on cinema c  (cost=0.00..1.02 rows=2 width=22) (actual time=0.004..0.005 rows=2 loops=1)
Planning Time: 0.412 ms
Execution Time: 0.218 ms
```
**4 con số quan trọng nhất cần đọc (ôn Ngày 9):**
- **`Execution Time: 0.218 ms`**: Chạy dưới 1/4 mili-giây.
- **`Buffers: shared hit=5`** *(0 `shared read`)*: Cả 5 trang 8KB đều đọc trực tiếp từ **RAM**, không chạm ổ đĩa!
- **Vì sao có `idx_showtime_start_time` mà Planner chọn `Seq Scan`?** Bảng 112 dòng chỉ nằm trong **3 trang đĩa (`shared hit=3`)** — đọc thẳng 3 trang nhanh hơn leo B-Tree! Khi bảng tăng lên hàng chục nghìn dòng, Planner tự đổi sang `Index Scan`.
- **`Sort Method: quicksort Memory: 26kB`**: Sort gọn trong RAM, không bị spill ra đĩa (`external merge Disk`).

## Lệnh #6: Nhảy sang `booking_db` & kiểm tra `pg_stat_user_indexes` (Săn Index "chết"!)
Ngay trong `psql`, chuyển thẳng sang `booking_db` (nếu hỏi mật khẩu, nhập `booking`; hoặc mở mới bằng `docker compose exec postgres psql -U booking -d booking_db`):
```text
cinema_db=> \c booking_db booking
You are now connected to database "booking_db" as user "booking".
```
Gõ `\d booking` sẽ thấy **Partial Index** cực xịn của `booking-service`:
```text
    "idx_booking_status_expires" btree (status, expires_at) WHERE status::text = 'PENDING'::text
```
*(Chỉ đánh index các đơn đang chờ thanh toán `PENDING` — 99% đơn cũ đã hoàn tất không tốn byte index nào!)*

Tiếp theo chạy truy vấn thống kê mức độ sử dụng mọi index trong `booking_db`:
```sql
SELECT relname                                      AS table_name,
       indexrelname                                 AS index_name,
       idx_scan,
       idx_tup_read,
       pg_size_pretty(pg_relation_size(indexrelid)) AS index_size
FROM pg_stat_user_indexes
ORDER BY idx_scan DESC, relname;
```
**Expected Output:**
```text
  table_name  |         index_name          | idx_scan | idx_tup_read | index_size
--------------+-----------------------------+----------+--------------+------------
 booking      | idx_booking_status_expires  |      412 |          128 | 16 kB
 outbox_event | idx_outbox_unpublished      |      380 |           45 | 16 kB
 booking      | booking_pkey                |       94 |           94 | 16 kB
 sold_seat    | idx_sold_seat_showtime      |       52 |          184 | 16 kB
 booking      | idx_booking_user_created    |       31 |           72 | 16 kB
 booking_seat | idx_booking_seat_booking_id |       28 |           65 | 16 kB
 sold_seat    | uq_sold_seat_showtime_code  |       19 |           19 | 16 kB
 booking      | idx_booking_showtime        |        0 |            0 | 16 kB
```
**Cách dùng trên Production:**
- **`idx_scan`**: Số lần PostgreSQL thực sự dùng index. `idx_booking_status_expires` (`412`) và `idx_outbox_unpublished` (`380`) cao vọt vì scheduler quét đơn hết hạn & outbox liên tục!
- **Săn index thừa:** Sau 1–3 tháng chạy thật, index nào **KHÔNG phải `PRIMARY KEY` / `UNIQUE`** có `idx_scan = 0` mà `index_size` hàng trăm MB chính là ứng cử viên `DROP INDEX CONCURRENTLY` để tăng tốc lệnh `INSERT`/`UPDATE`! *(Tuyệt đối giữ `uq_sold_seat_showtime_code` vì đó là lá chắn chống bán trùng ghế ở tầng DB!)*

**Thoát `psql`:** gõ `\q` rồi bấm Enter.

---

# CHƯƠNG 6: Bước Dọn Dẹp Cuối Lab (Bắt buộc) & Bảng Kiểm Tra Đầu Ra Ngày 13

## 6.1 Hoàn tác 100% file thử nghiệm về sạch tinh
Chạy lần lượt 4 lệnh sau trên **Windows PowerShell**:
```powershell
cd D:\cinema-booking

# 1. Xem mọi file đã sửa / tạo mới trong buổi Lab
git status

# 2. Khôi phục toàn bộ file gốc (ShowtimeService, application-test.yml, V1__init.sql, CinemaServiceIT...)
git checkout -- .

# 3. Xóa các file migration V3, V4 tạo thử ở Lab 3
Remove-Item -ErrorAction SilentlyContinue `
  cinema-service\src\main\resources\db\migration\V3__add_showtime_status_index.sql, `
  cinema-service\src\main\resources\db\migration\V4__idx_showtime_hot_concurrently.sql, `
  cinema-service\src\main\resources\db\migration\V4__idx_showtime_hot_concurrently.sql.conf

# 4. Xác nhận lại — PHẢI thấy "nothing to commit, working tree clean"
git status
```
**Dọn Docker sau Lab 4:**
- Tắt Postgres tiết kiệm RAM nhưng **giữ lại bảng & dữ liệu** cho hôm sau: `docker compose stop postgres`
- Chỉ khi bạn đã lỡ phá hỏng `cinema_db` thật (Lab 3B) và muốn **xóa trắng DB dựng lại từ đầu**: `docker compose down -v` *(cảnh báo: `-v` xóa toàn bộ volume dữ liệu local!)*.

## 6.2 Bảng kiểm tra đầu ra Ngày 13 (Self-Check)
- [ ] Chạy được `CinemaServiceIT` (IntelliJ hoặc `./scripts/mvn-docker.ps1`) và phân biệt rõ Unit Test (`*Test`, Mockito) vs Integration Test (`*IT`, Testcontainers).
- [ ] Bật được log SQL Hibernate 6 (`show-sql`, `format_sql`, `org.hibernate.orm.jdbc.bind: TRACE`, tắt `logging.structured.format.console: ""`).
- [ ] Nhận diện được lỗi N+1 trong log SQL, hiểu First-Level Cache & cách `ShowtimeRepository.withFilters` (`root.fetch`) gom về **1 câu `INNER JOIN`**, và biết chặn N+1 tự động bằng `Statistics.getPrepareStatementCount()`.
- [ ] Đọc hiểu trọn vẹn stacktrace `LazyInitializationException: could not initialize proxy [...] - no Session`, hiểu lý do đặt `open-in-view: false` và nhớ 3 cách sửa chuẩn (`JOIN FETCH`, DTO Projection, trả DTO trong `@Transactional`).
- [ ] Hiểu cơ chế Checksum của Flyway (**cấm sửa `V1`/`V2` đã chạy**) và biết tạo `CREATE INDEX CONCURRENTLY` bằng cặp file `.sql` + `.sql.conf` (`executeInTransaction=false`).
- [ ] Tự tin chạy 6 lệnh DBA trong `psql`: `\dt`, `\d`, `\di+`, `flyway_schema_history`, `EXPLAIN (ANALYZE, BUFFERS)`, và `pg_stat_user_indexes` trên cả `cinema_db` và `booking_db`.
- [ ] Đã chạy bước **Dọn dẹp** và `git status` báo `working tree clean`!

> **Chúc mừng bạn hoàn thành trọn vẹn Ngày 13!** Từ hôm nay, Hibernate, Flyway và PostgreSQL không còn là "hộp đen" nữa — bạn đã biết bật đèn soi thẳng từng câu SQL, từng dòng lock và từng byte index như một Backend Engineer thực thụ!
