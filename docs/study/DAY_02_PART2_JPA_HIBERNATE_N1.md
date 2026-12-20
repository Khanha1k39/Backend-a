# NGÀY 02 — PHẦN 2: JPA, HIBERNATE INTERNALS, N+1 QUERY & OSIV

> **Thời lượng đọc & nghiền ngẫm:** ~2 giờ  
> **Mục tiêu:** Hiểu tận gốc cách Hibernate vận hành dưới lớp vỏ `@Repository`, giải mã mọi bẫy hiệu năng/bộ nhớ (N+1, Proxy, Lombok, `MultipleBagFetchException`, `HHH90003004`, OSIV connection starvation) thông qua chính source code của dự án **`cinema-booking`**, và tự tin trả lời phỏng vấn Backend Spring Boot mức 2 năm kinh nghiệm.

---

## 1. Kiến trúc bên dưới JPA & Hibernate

### 1.1. Phân biệt 4 lớp: JDBC vs JPA vs Hibernate vs Spring Data JPA

Nhiều ứng viên 1–2 năm kinh nghiệm vẫn đánh đồng "JPA là Hibernate" hoặc tưởng `JpaRepository` tự nói chuyện trực tiếp với PostgreSQL. Thực tế đây là 4 tầng chồng lên nhau:

```mermaid
flowchart TB
    APP["Service Layer (ShowtimeService, BookingService)"]
    SDJ["Spring Data JPA — JpaRepository, Specification, @EntityGraph (Sinh implementation tự động)"]
    JPA["Jakarta Persistence API / JPA — jakarta.persistence.* (Chỉ là BẢN ĐẶC TẢ / Specification)"]
    HIB["Hibernate ORM — Session, PersistenceContext, Dirty Checking, ByteBuddy Proxy (Implementation)"]
    JDBC["JDBC + Driver — HikariCP + PostgreSQL Driver (Gửi SQL qua TCP socket & đọc ResultSet)"]
    DB[("PostgreSQL - cinema_db / booking_db / movie_db")]

    APP --> SDJ --> JPA --> HIB --> JDBC --> DB
```

**Phép ẩn dụ dễ nhớ:**
- **JDBC** là **hệ thống đường ống nước & van cơ khí**: bạn tự mở kết nối (`Connection`), tự viết SQL (`PreparedStatement`), tự map từng cột `rs.getString("movie_title")` vào object, tự `close()`.
- **JPA (`jakarta.persistence.*`)** là **bản quy chuẩn ổ cắm điện quốc gia (Specification)**: nó định nghĩa annotation `@Entity`, `@ManyToOne`, interface `EntityManager`, ngôn ngữ JPQL — *không chứa dòng code chạy thật nào*.
- **Hibernate ORM** là **nhà sản xuất thiết bị điện (Implementation)** hiện thực hóa chuẩn JPA (ngoài Hibernate còn EclipseLink, OpenJPA). Hibernate còn có các tính năng riêng vượt ngoài chuẩn JPA như `@BatchSize`, `@SQLRestriction`, `@DynamicUpdate`.
- **Spring Data JPA** là **bộ điều khiển nhà thông minh (Abstraction Layer)** bọc ngoài JPA/Hibernate: bạn chỉ cần khai báo `interface ShowtimeRepository extends JpaRepository<Showtime, Long>`, Spring tạo proxy runtime cho `SimpleJpaRepository` và dịch tên hàm như `findByUserIdOrderByCreatedAtDesc` thành JPQL rồi đẩy xuống `EntityManager`.

### 1.2. Persistence Context (First-Level Cache) là gì?

Mỗi khi một `@Transactional` bắt đầu, Spring mở một Hibernate `Session` (bản triển khai của `EntityManager`). Bên trong `Session` có một vùng nhớ RAM gọi là **Persistence Context** (hay **First-Level Cache — L1 Cache**), thực chất là một `Map<EntityKey(class, id), EntityInstance>` kèm theo **bản chụp trạng thái ban đầu (loaded state snapshot)** của từng entity.

**2 tính chất sống còn của L1 Cache:**
1. **Identity Guarantee (Repeatable Read ở mức object):** Trong cùng một transaction, nếu bạn gọi `showtimeRepository.findById(10L)` hai lần liên tiếp, Hibernate chỉ bắn **1 câu `SELECT` duy nhất**. Lần thứ 2 nó trả về **chính xác cùng 1 tham chiếu object trên Heap** (`s1 == s2` là `true`).
2. **Scope = 1 Transaction (không share giữa các request):** Hết `@Transactional` (khi `open-in-view: false`), Persistence Context bị xóa sạch. Muốn cache giữa nhiều request phải dùng L2 Cache hoặc Redis (như `movie-service` dùng Redis cache với `movie-ttl: 10m`).

### 1.3. Entity Lifecycle — 4 trạng thái vòng đời

Mọi JPA Entity đều đi qua 4 trạng thái sau trong vòng đời của nó:

```mermaid
stateDiagram-v2
    [*] --> Transient : new Showtime() / builder()
    Transient --> Managed : em.persist() / repo.save()
    [*] --> Managed : findById() / JPQL query
    Managed --> Detached : Transaction commit / em.detach() / em.clear()
    Detached --> Managed : em.merge() / repo.save()
    Managed --> Removed : em.remove() / repo.delete()
    Removed --> [*] : flush() + commit() -> SQL DELETE
```

| Trạng thái | Có trong Persistence Context? | Có dòng trong DB? | Ý nghĩa thực tế |
| :--- | :---: | :---: | :--- |
| **Transient (New)** | Không | Chưa | Object Java thuần mới `new` hoặc `.builder().build()`, Hibernate chưa biết sự tồn tại của nó. |
| **Managed (Persistent)** | **Có** | Có (hoặc sắp `INSERT` khi flush) | Đang được Hibernate theo dõi mọi thay đổi field (**Dirty Checking**). |
| **Detached** | Không (đã tách ra) | Có | Từng là `Managed`, nhưng Transaction đã đóng. Sửa field lúc này **không tự lưu xuống DB**; chạm vào quan hệ `LAZY` chưa load sẽ nổ `LazyInitializationException`. |
| **Removed** | Có (đánh dấu xóa) | Sắp xóa | Đã gọi `delete()`, câu `DELETE` sẽ chạy lúc `flush()`. |

### 1.4. Dirty Checking — Tại sao KHÔNG cần gọi `save()` khi sửa Entity đang `Managed`?

Khi Hibernate load một entity từ DB vào Persistence Context, nó lưu **2 bản**:
- Bản 1: Object Java trả cho code bạn dùng (`showtime`).
- Bản 2: Mảng `Object[] loadedState` (snapshot giá trị các cột lúc mới đọc từ DB).

Đến thời điểm **flush**, Hibernate duyệt tất cả entity `Managed` và so sánh từng field hiện tại với `loadedState`. Nếu khác nhau → đánh dấu **dirty** → tự sinh câu `UPDATE`.

Xem ngay code thật trong `cinema-service/.../application/ShowtimeService.java` (dòng 109–115):

```java
@Transactional
public ShowtimeDto updateHotFlag(Long id, boolean hot) {
    Showtime showtime = showtimeRepository.findByIdWithHallAndCinema(id)
            .orElseThrow(() -> ApiException.notFound("Showtime", id));
    showtime.setHot(hot);
    return ShowtimeDto.from(showtimeRepository.save(showtime));
}
```

**Chuyện gì xảy ra ở dòng 113–114?**
1. Dòng 111: `showtime` được load vào Persistence Context ở trạng thái **`Managed`**, snapshot lưu `hot = false`.
2. Dòng 113: `showtime.setHot(true)` làm thay đổi object trong RAM.
3. Dòng 114: Ngay cả khi bạn **xóa `showtimeRepository.save(showtime)`** và chỉ viết `return ShowtimeDto.from(showtime);`, khi method `@Transactional` kết thúc, Dirty Checking vẫn phát hiện `hot: false -> true` và tự động bắn `UPDATE showtime SET ... WHERE id = ?`!
4. Vậy gọi `save()` ở đây có hại không? Không gây thêm SQL query, vì `SimpleJpaRepository.save()` kiểm tra `entityInformation.isNew(entity)` → thấy `id != null` → gọi `em.merge(entity)` → thấy entity đã nằm sẵn trong Persistence Context nên trả lại chính nó. Tuy nhiên, hiểu Dirty Checking giúp bạn tránh hiểu nhầm rằng "chưa gọi `save()` thì DB không đổi" (rất hay dính bug: sửa nhầm field của entity `Managed` để tính toán tạm thời, cuối transaction Hibernate âm thầm `UPDATE` luôn xuống DB!).

> **Tip hiệu năng với `@Transactional(readOnly = true)`:**  
> Ở `ShowtimeService.search()` và `getShowtimeDetail()`, dự án gắn `@Transactional(readOnly = true)`. Spring sẽ chuyển Hibernate `FlushMode` sang `MANUAL` và **không tạo `loadedState` snapshot** cho từng entity đọc ra → tiết kiệm đáng kể RAM và bỏ qua hoàn toàn chi phí so sánh Dirty Checking khi kết thúc transaction!

### 1.5. `flush()` vs `commit()` — Đừng bao giờ nhầm lẫn!

Nhiều dev tưởng `flush()` là lưu vĩnh viễn vào DB. **Sai!**

- **`flush()`** = **Đồng bộ hóa Persistence Context → Database** (đẩy các câu `INSERT`/`UPDATE`/`DELETE` đang xếp hàng trong bộ đệm Hibernate xuống DB thông qua JDBC trong **cùng transaction đang mở**). Dữ liệu đã nằm trong bảng tạm/undo log của DB để các câu `SELECT` sau đó trong cùng transaction nhìn thấy, **nhưng CHƯA bền vững (durable)** — nếu sau đó ném `RuntimeException`, DB vẫn **ROLLBACK sạch** mọi thứ đã `flush()`!
- **`commit()`** = Gọi `flush()` (nếu còn thay đổi chưa đẩy) **+ gửi lệnh `COMMIT` xuống DB** → dữ liệu chính thức bền vững và visible cho các transaction khác.

**Hibernate tự động gọi `flush()` vào 3 thời điểm (với `FlushModeType.AUTO` mặc định):**
1. Trước khi transaction `commit()`.
2. Trước khi chạy một JPQL/Criteria query có liên quan tới bảng đang có thay đổi pending trong Persistence Context (để query đọc được dữ liệu mới nhất).
3. Khi gọi `em.persist()` cho entity dùng `@GeneratedValue(strategy = GenerationType.IDENTITY)` (như `Cinema`, `Hall`, `Showtime`, `Movie`, `BookingSeat`): vì PostgreSQL `BIGSERIAL`/`IDENTITY` chỉ sinh ID **sau khi chạy `INSERT`**, Hibernate **buộc phải bắn `INSERT` ngay lập tức** (không thể gom batch insert cuối transaction!). Ngược lại, `Booking` dùng `UUID` tự gán từ Java nên không bị ép `INSERT` sớm.

---

## 2. Proxy, `LAZY` vs `EAGER` & Bẫy Lombok trên `@Entity`

### 2.1. Hibernate tạo Proxy bằng ByteBuddy như thế nào?

Khi bạn load `Showtime` mà quan hệ `hall` là `FetchType.LAZY`:

```java
// Showtime.java (dòng 44-46)
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "hall_id", nullable = false)
private Hall hall;
```

Hibernate chỉ chạy `SELECT id, movie_id, ..., hall_id FROM showtime WHERE id = ?`. Nó có `hall_id = 5`, nhưng chưa có `hall.name` hay `hall.rows`. Thay vì gán `hall = null`, Hibernate dùng thư viện **ByteBuddy** tạo ra một **subclass động lúc runtime** kế thừa từ `Hall`:

```text
Hall$HibernateProxy$8xK2mQ  extends  Hall
  ├── $$_hibernate_interceptor : ByteBuddyInterceptor
  │     ├── entityName = "com.cinema.cinema.domain.Hall"
  │     ├── id         = 5L
  │     ├── session    = SessionImpl (hoặc null nếu đã Detached!)
  │     └── target     = null (chưa load từ DB)
  └── override getName(), getRows(), getCinema()...
        -> nếu target == null:
             kiểm tra session còn mở không?
               - Còn mở  -> bắn SELECT * FROM hall WHERE id = 5 -> gán target -> trả về target.getName()
               - Đã đóng -> NÉM LazyInitializationException!
```

**2 hệ quả cực quan trọng của cơ chế Proxy này:**
1. **Entity class không được `final`** và **phải có constructor không tham số (`public` hoặc `protected`)** — đó là lý do `Booking.java` (dòng 94) và `BookingSeat.java` (dòng 36) đều khai báo `protected Booking() {}`. Nếu class `final`, ByteBuddy không thể `extends` để tạo proxy, `LAZY` sẽ âm thầm bị vô hiệu hóa thành `EAGER`!
2. **Gọi `showtime.getHall().getId()` có bắn SQL không?** Khi annotation `@Id` đặt trên field (Field Access — chuẩn trong `cinema-booking`), ở Hibernate 6+, gọi `getId()` trên proxy có thể lấy trực tiếp từ `ByteBuddyInterceptor.id` mà **không cần initialize proxy** (vì `hall_id` đã có sẵn từ bảng `showtime`). Nhưng gọi bất kỳ getter nào khác (`getName()`, `getCinema()`) sẽ lập tức kích hoạt SQL `SELECT`.

### 2.2. Mặc định `FetchType` của các Annotation quan hệ

Đây là câu hỏi "bẫy kinh điển" trong phỏng vấn — bạn **phải thuộc lòng**:

| Annotation | `FetchType` MẶC ĐỊNH theo JPA spec | Quy tắc vàng trong thực tế |
| :--- | :--- | :--- |
| `@ManyToOne` | **`EAGER`** ⚠️ (Nguy hiểm!) | **Luôn ghi tường minh `fetch = FetchType.LAZY`** |
| `@OneToOne` | **`EAGER`** ⚠️ (Nguy hiểm!) | **Luôn ghi tường minh `fetch = FetchType.LAZY`** |
| `@OneToMany` | `LAZY` | Giữ `LAZY` (như `Booking.seats`) |
| `@ManyToMany` | `LAZY` | Giữ `LAZY` |
| `@ElementCollection` | `LAZY` | Giữ `LAZY` (như `Movie.genres`, `Movie.cast`) |

> **Tại sao `cinema-booking` viết chuẩn?**  
> Mở `Hall.java:31`, `Seat.java:33`, `Showtime.java:44`, `BookingSeat.java:23`: **100% các `@ManyToOne` đều tường minh `fetch = FetchType.LAZY`**.  
> Nếu quên `LAZY` trên `@ManyToOne`, mỗi lần chạy `showtimeRepository.findAll()` (JPQL), Hibernate **không tự JOIN** như `findById()`, mà sẽ bắn **thêm hàng loạt câu `SELECT` lẻ tẻ** để load `Hall` rồi tiếp tục load `Cinema` (vì `Hall.cinema` cũng `EAGER`!) ngay cả khi bạn không hề dùng đến tên rạp!

### 2.3. Tại sao CẤM dùng `@Data`, `@EqualsAndHashCode`, `@ToString` mặc định của Lombok trên `@Entity`?

Hãy nhìn vào tất cả các Entity trong `cinema-booking` (`Cinema`, `Hall`, `Seat`, `Showtime`, `Movie`):

```java
@Entity
@Table(name = "showtime")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Showtime { ... }
```

Tác giả repo **cố tình tránh `@Data`**, chỉ dùng `@Getter` + `@Setter`. Vì `@Data` = `@Getter` + `@Setter` + **`@ToString`** + **`@EqualsAndHashCode`** + `@RequiredArgsConstructor`, kéo theo **4 thảm họa**:

1. **Thảm họa 1 — `@ToString` gây N+1, `LazyInitializationException` hoặc `StackOverflowError`:**  
   `@ToString` sinh code in **tất cả các field**, kể cả quan hệ `LAZY` (`hall`, `seats`). Chỉ cần một dòng `log.debug("Loaded {}", showtime)` hoặc IDE debugger gọi `toString()` → kích hoạt SQL load `Hall` → `Hall.toString()` load `Cinema` → N+1 bùng nổ! Nếu quan hệ 2 chiều (`Booking` ↔ `BookingSeat`), `Booking.toString()` gọi `BookingSeat.toString()` gọi ngược `Booking.toString()` → **`StackOverflowError` sập thread**!
2. **Thảm họa 2 — `@EqualsAndHashCode` mặc định phá hỏng `HashSet` / `HashMap` khi `id` đổi từ `null` → số:**  
   Entity mới tạo (`Transient`) có `id = null`, `hashCode()` ra giá trị `H1`. Bạn bỏ nó vào `Set<Showtime>`. Sau đó bạn `save()` → DB sinh `id = 42L` → `hashCode()` đổi sang `H2`! Giờ bạn gọi `set.contains(showtime)` → `HashSet` tra sai bucket `H2` trong khi object nằm ở bucket `H1` → trả về **`false`** dù object đang nằm sờ sờ trong Set!
3. **Thảm họa 3 — `@EqualsAndHashCode` so sánh mọi field kích hoạt `LAZY` load + sai với Proxy:**  
   Lombok sinh `if (!(o instanceof Showtime))` và đọc trực tiếp `this.hall`, `other.hall` (field access thay vì getter). Trên Hibernate Proxy, các field trên lớp con proxy đều là **`null`** (dữ liệu thật nằm trong `target`) → `equals()` trả về **`false` sai bét** giữa proxy và real entity cùng ID!
4. **Thảm họa 4 — `@Setter` cho `@Id` / `@Version`:**  
   Cho phép code nghiệp vụ vô tình ghi đè `id` hoặc `version` làm hỏng Persistence Context và Optimistic Locking. (Đó là lý do `Booking.java` không dùng `@Setter` mà dùng domain methods như `confirm()`, `cancel()`, `expire()`).

**Cách viết `equals`/`hashCode` đúng chuẩn cho JPA Entity (nếu cần đưa vào `Set`):**
- Cách 1 (đơn giản & an toàn nhất cho DB-generated `@Id`): `hashCode()` trả về hằng số `getClass().hashCode()` (hoặc `Hibernate.getClass(this).hashCode()`), còn `equals()` so sánh `id != null && Objects.equals(id, other.getId())` kèm xử lý `HibernateProxy`.
- Cách 2 (tối ưu nhất nếu có **Natural Key / Business Key** bất biến như `UUID` tự gán hoặc `ticketCode` / `isbn`): dùng `@NaturalId` để tính `equals`/`hashCode` vì nó không bao giờ đổi trước và sau `persist()`.

### 2.4. `CascadeType` & `orphanRemoval = true` (trích `Booking.java`)

Xem dòng 89–92 của `booking-service/.../domain/Booking.java`:

```java
@OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
@OrderBy("seatCode ASC")
@BatchSize(size = 50)
private List<BookingSeat> seats = new ArrayList<>();
```

- **`mappedBy = "booking"`:** Khai báo `BookingSeat.booking` mới là **owning side** (bên giữ khóa ngoại `booking_id` trong DB). Nhờ có `mappedBy`, Hibernate không tạo bảng trung gian thừa `booking_booking_seat`. Khi thêm ghế mới, **bắt buộc set cả 2 chiều** (xem `Booking.createPending` dòng 132: `booking.seats.add(new BookingSeat(booking, ...))` — truyền `booking` vào constructor để `BookingSeat.booking` không bị `null`).
- **`cascade = CascadeType.ALL`:** Mọi thao tác persistence trên cha (`Booking`) tự động lan xuống con (`BookingSeat`):
  - `PERSIST`: `bookingRepository.save(booking)` → tự `INSERT` luôn danh sách `seats` mà không cần `BookingSeatRepository`.
  - `MERGE` / `REMOVE` / `REFRESH` / `DETACH`: xóa `Booking` → tự xóa hết `BookingSeat`.
  - ⚠️ **Cảnh báo phỏng vấn:** Chỉ đặt `CascadeType.ALL` / `REMOVE` từ **Aggregate Root → Entity con phụ thuộc hoàn toàn vòng đời** (`Booking → BookingSeat`). **Tuyệt đối không** đặt `CascadeType.REMOVE` ở chiều `@ManyToOne` (`BookingSeat → Booking`) hay ở quan hệ `@ManyToMany` (xóa 1 bộ phim mà cascade xóa sạch thể loại/diễn viên của các phim khác!).
- **`orphanRemoval = true`:** Khác gì với `CascadeType.REMOVE`?
  - `CascadeType.REMOVE` chỉ xóa `BookingSeat` khi bạn xóa **cha** (`bookingRepository.delete(booking)`).
  - `orphanRemoval = true` xóa `BookingSeat` ngay cả khi **cha vẫn sống**, chỉ cần bạn **gỡ phần tử đó khỏi list của cha** (`booking.seats.remove(seat)` hoặc `booking.seats.clear()`) → Hibernate nhận ra `BookingSeat` bị "mồ côi" (không còn cha nào trỏ tới) và tự bắn `DELETE FROM booking_seat WHERE id = ?` lúc flush!

---

## 3. Mổ xẻ Lỗi N+1 Query & 4 Vũ khí diệt N+1

### 3.1. Lỗi N+1 Query là gì? Xem log SQL thật trước khi tối ưu

**Định nghĩa:** Thay vì lấy danh sách cha + con trong 1–2 câu SQL, ứng dụng chạy **1 câu SQL** lấy ra `N` bản ghi cha, rồi khi duyệt vòng lặp chạm vào quan hệ `LAZY` của từng cha, Hibernate bắn thêm **`N` câu SQL lẻ** (hoặc `2N` nếu đi sâu 2 tầng). Tổng cộng **1 + N** (hoặc **1 + 2N**) round-trip mạng tới DB!

#### Kịch bản A: `Showtime → Hall → Cinema` (N+1 hai tầng!)

Giả sử trong `ShowtimeService.search()` ta gọi `showtimeRepository.findAll()` bình thường (KHÔNG dùng `JOIN FETCH`), DB có **20 suất chiếu** hôm nay, sau đó map sang `ShowtimeDto.from(showtime)` (trích `ShowtimeDto.java` dòng 22–24):

```java
public static ShowtimeDto from(Showtime showtime) {
    var hall = showtime.getHall();       // <-- Trigger SQL load Hall!
    var cinema = hall.getCinema();       // <-- Trigger SQL load Cinema!
    return new ShowtimeDto(..., cinema.getName(), ..., hall.getName(), ...);
}
```

**Log SQL thảm họa bắn xuống `cinema_db` (1 + N + M queries):**

```sql
-- Query 1: Lấy 20 showtimes
SELECT s.id, s.base_price, s.created_at, s.end_time, s.hall_id, s.hot, s.movie_id, ...
FROM showtime s ORDER BY s.start_time ASC, s.id ASC;

-- Showtime #1 (hall_id = 3, cinema_id = 1):
SELECT h.id, h.cinema_id, h.cols, h.name, h.rows FROM hall h WHERE h.id = 3;   -- Query 2
SELECT c.id, c.address, c.city, c.name FROM cinema c WHERE c.id = 1;           -- Query 3

-- Showtime #2 (hall_id = 7, cinema_id = 2):
SELECT h.id, h.cinema_id, h.cols, h.name, h.rows FROM hall h WHERE h.id = 7;   -- Query 4
SELECT c.id, c.address, c.city, c.name FROM cinema c WHERE c.id = 2;           -- Query 5
...
-- (Nếu hall_id trùng trong cùng tx, L1 Cache đỡ lại; nếu 20 suất thuộc 20 phòng khác nhau ở 10 rạp -> 1 + 20 + 10 = 31 câu SQL!)
```

#### Kịch bản B: `Booking → BookingSeat` (1-to-Many N+1)

Giả sử trang lịch sử đặt vé gọi `findByUserId(userId)` (không `@EntityGraph`, không `@BatchSize`) trả về 50 booking, rồi map từng booking gọi `booking.seatCodes()`:

```sql
-- Query 1:
SELECT b.id, b.cinema_name, b.status, ... FROM booking b WHERE b.user_id = 'u-123';

-- Query 2..51 (50 câu lẻ tẻ!):
SELECT s.id, s.booking_id, s.price, s.seat_code, s.seat_type FROM booking_seat s WHERE s.booking_id = 'uuid-01';
SELECT s.id, s.booking_id, s.price, s.seat_code, s.seat_type FROM booking_seat s WHERE s.booking_id = 'uuid-02';
...
SELECT s.id, s.booking_id, s.price, s.seat_code, s.seat_type FROM booking_seat s WHERE s.booking_id = 'uuid-50';
```

Mỗi round-trip DB tốn ~1–2ms → 51 câu mất ~100ms chỉ để đọc 1 màn hình, chưa kể khóa connection và làm bão hòa CPU PostgreSQL khi có 200 user đồng thời!

---

### 3.2. Bốn vũ khí diệt N+1 (có trích dẫn trực tiếp từ `cinema-booking`)

#### Vũ khí 1: JPQL `JOIN FETCH`

Trích `cinema-service/.../persistence/ShowtimeRepository.java` (dòng 30–31):

```java
@Query("SELECT s FROM Showtime s JOIN FETCH s.hall h JOIN FETCH h.cinema WHERE s.id = :id")
Optional<Showtime> findByIdWithHallAndCinema(@Param("id") Long id);
```

- **Khác biệt giữa `JOIN` và `JOIN FETCH`:**
  - `JOIN s.hall h` chỉ dùng bảng `hall` trong mệnh đề `WHERE`/`ORDER BY`, **KHÔNG** nhét cột của `hall` vào `SELECT` → `s.getHall()` vẫn là Proxy chưa load!
  - `JOIN FETCH s.hall h` vừa `INNER JOIN` (hoặc `LEFT JOIN FETCH` nếu quan hệ nullable), vừa kéo toàn bộ cột của `hall` và `cinema` vào mệnh đề `SELECT` để Hibernate hydrate luôn thành object thật trong Persistence Context.

**Log SQL sau khi tối ưu (DUY NHẤT 1 câu SQL!):**

```sql
SELECT s.id, s.base_price, s.hall_id, s.movie_title, ...,
       h.id, h.cinema_id, h.cols, h.name, h.rows,
       c.id, c.address, c.city, c.name
FROM showtime s
INNER JOIN hall h   ON h.id = s.hall_id
INNER JOIN cinema c ON c.id = h.cinema_id
WHERE s.id = 10;
```

---

#### Vũ khí 2: Criteria `Specification` với `root.fetch(...)`

Khi màn hình tìm kiếm có nhiều bộ lọc động (`movieId`, `cinemaId`, `date` đều optional), ta dùng `JpaSpecificationExecutor` + `Specification`. Trích `ShowtimeRepository.java` (dòng 33–58):

```java
static Specification<Showtime> withFilters(Long movieId, Long cinemaId, Instant fromInclusive, Instant toExclusive) {
    return (root, query, cb) -> {
        Join<?, ?> hallJoin;
        if (Long.class != query.getResultType() && long.class != query.getResultType()) {
            Fetch<Object, Object> hallFetch = root.fetch("hall", JoinType.INNER);
            hallFetch.fetch("cinema", JoinType.INNER);
            hallJoin = (Join<?, ?>) hallFetch;
        } else {
            hallJoin = root.join("hall", JoinType.INNER);
        }
        var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
        if (movieId != null) {
            predicates.add(cb.equal(root.get("movieId"), movieId));
        }
        if (cinemaId != null) {
            predicates.add(cb.equal(hallJoin.get("cinema").get("id"), cinemaId));
        }
        // ... predicates for fromInclusive, toExclusive
        return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
    };
}
```

**Giải mã 2 chi tiết "ăn điểm tuyệt đối" khi phỏng vấn trong đoạn code trên:**
1. **Tại sao phải có `if (Long.class != query.getResultType() && long.class != query.getResultType())`?**  
   Khi bạn gọi `findAll(spec, pageable)` hoặc `count(spec)`, Spring Data JPA dùng **lại đúng `Specification` này** để sinh 2 câu query:
   - Câu data: `SELECT s FROM Showtime s ...` → `query.getResultType()` là `Showtime.class` → **ĐƯỢC PHÉP `root.fetch(...)`**.
   - Câu count: `SELECT COUNT(s) FROM Showtime s ...` → `query.getResultType()` là **`Long.class`** (hoặc `long.class`). Nếu vẫn gọi `root.fetch("hall")`, Hibernate sẽ **crash ngay lập tức** với lỗi:  
     `org.hibernate.query.SemanticException: Query specified join fetching, but the owner of the fetched association was not present in the select list`!  
   Vì vậy ở nhánh `else`, ta chỉ dùng `root.join("hall")` (không fetch) để vẫn lọc được `WHERE cinema_id = :cinemaId` cho câu `COUNT`.
2. **Tại sao lại ép kiểu `hallJoin = (Join<?, ?>) hallFetch;` thay vì gọi thêm `root.join("hall")`?**  
   Nếu bạn gọi vừa `root.fetch("hall")` vừa `root.join("hall")`, Hibernate sẽ sinh **2 lần `INNER JOIN hall h1 ... INNER JOIN hall h2`** thừa thãi trong SQL! Trong Hibernate, object trả về từ `root.fetch(...)` implement cả interface `Join`, nên ép kiểu giúp tái sử dụng **đúng 1 alias `INNER JOIN hall`** cho cả fetch lẫn điều kiện `WHERE`.

---

#### Vũ khí 3: `@EntityGraph`

Nếu không muốn viết tay câu JPQL dài dòng cho các derived query method của Spring Data JPA, dùng `@EntityGraph`. Trích `booking-service/.../persistence/BookingRepository.java` (dòng 20–27):

```java
@EntityGraph(attributePaths = "seats")
Optional<Booking> findWithSeatsById(UUID id);

@EntityGraph(attributePaths = "seats")
Optional<Booking> findWithSeatsByTicketCode(String ticketCode);

@EntityGraph(attributePaths = "seats")
List<Booking> findByUserIdOrderByCreatedAtDesc(String userId);
```

- **Bản chất:** `@EntityGraph(attributePaths = "seats")` sinh ra **`LEFT OUTER JOIN`** (chứ không phải `INNER JOIN`), nên ngay cả khi booking có 0 ghế, bản ghi cha vẫn không bị mất. Có thể fetch nhiều tầng bằng dấu chấm: `attributePaths = {"hall", "hall.cinema"}`.
- **SQL bắn ra cho `findByUserIdOrderByCreatedAtDesc("u-123")`:**

```sql
SELECT b.id, b.cinema_name, b.status, ...,
       s.booking_id, s.id, s.price, s.seat_code, s.seat_type
FROM booking b
LEFT JOIN booking_seat s ON b.id = s.booking_id
WHERE b.user_id = 'u-123'
ORDER BY b.created_at DESC, s.seat_code ASC;
```

> Lưu ý: Từ **Hibernate 6+**, Hibernate tự động loại bỏ duplicate entity cha (như `DISTINCT` trong bộ nhớ) khi `JOIN FETCH` / `@EntityGraph` một collection `@OneToMany`, không còn phải viết `SELECT DISTINCT b` thủ công như Hibernate 5 nữa!

---

#### Vũ khí 4: `@BatchSize` (Vũ khí thầm lặng cực mạnh!)

Trích `Booking.java` (dòng 89–92) và `Movie.java` (dòng 53–69):

```java
// Booking.java (dòng 89-92)
@OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
@OrderBy("seatCode ASC")
@BatchSize(size = 50)
private List<BookingSeat> seats = new ArrayList<>();
```

```java
// Movie.java (dòng 53-69)
@ElementCollection
@CollectionTable(name = "movie_genre", joinColumns = @JoinColumn(name = "movie_id"))
@Column(name = "genre", nullable = false, length = 60)
@BatchSize(size = 32)
private Set<String> genres = new LinkedHashSet<>();

@ElementCollection
@CollectionTable(name = "movie_cast", joinColumns = @JoinColumn(name = "movie_id"))
@OrderColumn(name = "cast_order")
@Column(name = "actor_name", nullable = false, length = 150)
@BatchSize(size = 32)
private List<String> cast = new ArrayList<>();
```

**Cơ chế hoạt động của `@BatchSize(size = 50)`:**  
Giả sử bạn load 1 trang gồm **20 `Booking`** bằng `bookingRepository.findByStatus(CONFIRMED, PageRequest.of(0, 20))` (chú ý dòng 29 `BookingRepository.java` — **không có `@EntityGraph`**!).  
Lúc duyệt tới `booking[0].getSeats()`, thay vì chỉ load ghế của 1 booking đó, Hibernate nhìn vào Persistence Context, gom tối đa **50 booking chưa load seats** và bắn **1 câu SQL dùng `IN (...)` (hoặc `= ANY(?)` trên PostgreSQL)**:

```sql
-- Query 1: Lấy 20 bookings có LIMIT/OFFSET chuẩn ở DB
SELECT b.* FROM booking b WHERE b.status = 'CONFIRMED' ORDER BY b.created_at DESC LIMIT 20 OFFSET 0;

-- Query 2: Đếm tổng cho Page<Booking>
SELECT COUNT(b.id) FROM booking b WHERE b.status = 'CONFIRMED';

-- Query 3: Chạm booking[0].getSeats() -> gom luôn cả 20 booking_id trong 1 nhát!
SELECT s.booking_id, s.id, s.price, s.seat_code, s.seat_type
FROM booking_seat s
WHERE s.booking_id IN ('uuid-01', 'uuid-02', ..., 'uuid-20')
ORDER BY s.seat_code ASC;
```

Từ **1 + 20 = 21 queries** giảm xuống còn **1 + 1 = 2 queries** (cộng 1 câu count) — tức từ $O(N)$ xuống $O(\lceil N / B \rceil)$! Bạn cũng có thể cấu hình global cho toàn app bằng `spring.jpa.properties.hibernate.default_batch_fetch_size: 50`.

---

### 3.3. Hai cái bẫy nâng cao của `JOIN FETCH` (câu hỏi phân loại Junior vs Mid/Senior!)

#### Bẫy (a): `MultipleBagFetchException` khi `JOIN FETCH` 2 `List` cùng lúc

**Lỗi gì vậy?**  
Trong Hibernate, một `List<T>` **không có `@OrderColumn`** được gọi là **`Bag`** (collection không có thứ tự cố định và cho phép trùng lặp). Nếu một Entity có 2 `@OneToMany` hoặc `@ElementCollection` dạng `List` (ví dụ `List<String> genres` và `List<String> cast`) và bạn cố viết:

```java
// ❌ NỔ NGAY MultipleBagFetchException!
@Query("SELECT m FROM Movie m LEFT JOIN FETCH m.genres LEFT JOIN FETCH m.cast")
List<Movie> findAllWithGenresAndCast();
```

Hibernate ném: `org.hibernate.loader.MultipleBagFetchException: cannot simultaneously fetch multiple bags`.

**Tại sao Hibernate cấm?**  
1. **Tích Đề-các (Cartesian Product):** 1 phim có 5 thể loại và 20 diễn viên → `JOIN` ra $5 \times 20 = 100$ dòng cho 1 bộ phim! 100 phim → 10.000 dòng truyền qua mạng.
2. **Không xác định được phần tử trùng thật hay trùng do JOIN:** Vì `Bag` cho phép phần tử trùng lặp, Hibernate không biết 2 dòng giống nhau là do có thật trong list hay do nhân chéo từ bảng kia.

**3 cách xử lý chuẩn:**
1. **Cách hay nhất (đang dùng trong `Movie.java` & `MovieRepository.java`):** Không `JOIN FETCH` nhiều collection cùng lúc! Gắn `@BatchSize(size = 32)` trên từng collection (`genres`, `cast`) — query chính trả về 30 phim, rồi 1 câu `IN` lấy hết `genres` + 1 câu `IN` lấy hết `cast` = **3 câu SQL gọn nhẹ, không tích Đề-các!**
2. **Tách thành 2 câu query liên tiếp trong cùng 1 `@Transactional`:**
   - Query 1: `SELECT m FROM Movie m LEFT JOIN FETCH m.genres WHERE ...`
   - Query 2: `SELECT m FROM Movie m LEFT JOIN FETCH m.cast WHERE m IN :movies`  
   Nhờ **L1 Cache**, Query 2 tự động gắn `cast` vào đúng các object `Movie` đã được load ở Query 1!
3. **Đổi 1 trong 2 `List` thành `Set`** (như `Movie.genres` là `Set<String>`): hết lỗi `MultipleBagFetchException`, **nhưng vẫn dính Cartesian Product** nên chỉ dùng khi collection rất nhỏ!

---

#### Bẫy (b): Phân trang `Pageable` + `JOIN FETCH` (hoặc `@EntityGraph`) trên `@OneToMany` → `HHH90003004` (Sát thủ OOM!)

Giả sử ai đó "tối ưu" dòng 29 của `BookingRepository.java` bằng cách gắn `@EntityGraph` vào hàm có `Pageable`:

```java
// ❌ THẢM HỌA PRODUCTION!
@EntityGraph(attributePaths = "seats")
Page<Booking> findByStatus(BookingStatus status, Pageable pageable);
```

**Chuyện kinh hoàng gì sẽ xảy ra ở SQL?**  
Giả sử DB có **500.000 `Booking`**, mỗi booking có 4 `BookingSeat` = **2.000.000 dòng sau khi `LEFT JOIN`**.  
Nếu SQL thêm `LIMIT 20`, DB sẽ cắt ở **20 dòng ghế** (tương đương chỉ 5 booking, thậm chí cắt đứt giữa chừng ghế của booking thứ 6!). Hibernate biết điều này nên **NÓ BỎ LUÔN `LIMIT` VÀ `OFFSET` KHỎI CÂU SQL**, in ra dòng log cảnh báo chí mạng:

```text
WARN o.h.orm.query : HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory
```

Và nó chạy:

```sql
-- KHÔNG CÓ LIMIT, KHÔNG CÓ OFFSET! KÉO CẢ 2.000.000 DÒNG VỀ RAM JVM!
SELECT b.*, s.* FROM booking b LEFT JOIN booking_seat s ON b.id = s.booking_id
WHERE b.status = 'CONFIRMED';
```

Sau đó Hibernate tự cắt lấy 20 booking đầu tiên **bằng RAM của JVM** → **OutOfMemoryError (OOM)** sập container ngay trên Production!

*(Lưu ý: `Pageable` + `JOIN FETCH` trên **`@ManyToOne` / `@OneToOne`** như `Showtime → Hall → Cinema` thì **AN TOÀN 100%**, vì 1 `Showtime` chỉ nối đúng 1 `Hall` và 1 `Cinema`, số dòng không bị nhân lên, DB vẫn chạy `LIMIT/OFFSET` bình thường!)*

**2 cách sửa chuẩn cho `Pageable` + `@OneToMany`:**

1. **Cách 1 — Dùng `@BatchSize` (chính là cách `Booking.java` + `BookingRepository.java` đang làm!):**  
   Bỏ `@EntityGraph` khỏi `Page<Booking> findByStatus(...)`, giữ `@BatchSize(size = 50)` trên `Booking.seats`. DB chạy `LIMIT 20 OFFSET 0` chuẩn chỉnh, sau đó thêm đúng 1 câu `WHERE booking_id IN (...)` lấy ghế của 20 booking đó.
2. **Cách 2 — 2-Step Query (Lấy ID phân trang trước, rồi `JOIN FETCH` theo `IN :ids`):**

```java
// Bước 1: Chỉ lấy đúng 20 UUID theo Pageable (SQL có LIMIT 20 OFFSET 0 cực nhanh, tận dụng Index-Only Scan)
@Query("SELECT b.id FROM Booking b WHERE b.status = :status")
Page<UUID> findIdsByStatus(@Param("status") BookingStatus status, Pageable pageable);

// Bước 2: JOIN FETCH chỉ đúng 20 booking đó (KHÔNG có Pageable -> không HHH90003004)
@Query("SELECT b FROM Booking b LEFT JOIN FETCH b.seats WHERE b.id IN :ids")
List<Booking> findAllWithSeatsByIdIn(@Param("ids") List<UUID> ids);
```

*(Nhớ giữ lại thứ tự sắp xếp của Bước 1 bằng cách sắp xếp lại list kết quả theo thứ tự `ids`, vì `WHERE id IN (...)` không đảm bảo thứ tự!)*

### Bảng so sánh nhanh 4 vũ khí diệt N+1

| Vũ khí | Số câu SQL | An toàn với `Pageable` (`@OneToMany`)? | An toàn với 2+ collections? | Khi nào dùng? |
| :--- | :---: | :---: | :---: | :--- |
| **JPQL `JOIN FETCH`** | 1 | ❌ (`HHH90003004`) | ❌ (`MultipleBagFetch`) | Query đơn lẻ hoặc `@ManyToOne`, cần kiểm soát SQL chặt (`ShowtimeRepository.findByIdWithHallAndCinema`) |
| **Criteria `root.fetch`** | 1 | ✅ cho `@ManyToOne`, ❌ cho `@OneToMany` | ❌ | Filter động nhiều điều kiện (`ShowtimeRepository.withFilters`) |
| **`@EntityGraph`** | 1 | ❌ (`HHH90003004`) | ❌ | Derived query ngắn gọn không phân trang (`BookingRepository.findByUserIdOrderByCreatedAtDesc`) |
| **`@BatchSize`** | $1 + \lceil N/B \rceil$ | **✅ Rất an toàn** | **✅ Không Cartesian** | Phân trang `@OneToMany` (`Booking.seats`) hoặc nhiều `@ElementCollection` (`Movie.genres` + `Movie.cast`) |

---

## 4. Deep-dive `spring.jpa.open-in-view: false` (OSIV) & DTO Projection

### 4.1. OSIV (`Open Session In View`) là gì và tại sao mặc định Spring Boot lại bật `true`?

Trong Spring Boot, **`spring.jpa.open-in-view` mặc định là `true`** (Spring thậm chí phải in dòng WARN lúc khởi động để nhắc bạn tắt đi!).  
Mục đích lịch sử của OSIV là để các ứng dụng MVC kiểu cũ (Thymeleaf/JSP) có thể render view ở Controller/View mà vẫn gọi được `showtime.getHall().getName()` không bị `LazyInitializationException`.

Để làm được điều đó, Spring gắn một Filter (`OpenEntityManagerInViewInterceptor`) **mở Persistence Context ngay từ khi HTTP Request vừa vào Controller và giữ sống cho tới tận khi JSON response đã gửi xong cho client!**

### 4.2. Sơ đồ Timeline: Chiếm dụng HikariCP Connection khi `open-in-view: true` vs `false`

Trong `booking-service/src/main/resources/application.yml`:
```yaml
spring:
  threads:
    virtual:
      enabled: true             # Hàng nghìn Virtual Thread chạy đồng thời
  datasource:
    hikari:
      maximum-pool-size: 20     # Nhưng chỉ có đúng 20 DB connection!
  jpa:
    open-in-view: false         # ĐÃ TẮT OSIV ở cả 3 service!
```

Hãy xem thời gian một **HikariCP Connection** bị giữ (ký hiệu `████`) trong 1 HTTP request mất tổng cộng **650ms**:

```text
[1] KHI spring.jpa.open-in-view = true (MẶC ĐỊNH — RẤT NGUY HIỂM!)
─────────────────────────────────────────────────────────────────────────────────────► Thời gian
HTTP Request  │ Auth/ │ Service @Transactional │ Gọi gRPC/HTTP sang │ Serialize JSON  │ HTTP Resp
vào Filter    │ Valid │ (Query DB: 15ms)       │ service khác(500ms)│ + ghi socket    │ xong
              │ (10ms)│                        │                    │ (125ms)         │
              │       │                        │                    │                 │
EntityManager │◄──────┴────────────────────────┴────────────────────┴────────────────►│ (640ms)
HikariCP Conn │       ████████████████████████████████████████████████████████████████│ (630ms!)
                      ▲                                                               ▲
                 Mượn conn                                                      Mới trả conn!
                 (lúc chạy SQL đầu tiên)                    (Nếu Jackson serialize đụng field LAZY
                                                             -> Bắn thêm SQL lén lút ngoài @Transactional!)

[2] KHI spring.jpa.open-in-view = false (CHUẨN PRODUCTION — NHƯ cinema-booking)
─────────────────────────────────────────────────────────────────────────────────────► Thời gian
HTTP Request  │ Auth/ │ Service @Transactional │ Gọi gRPC/HTTP sang │ Serialize JSON  │ HTTP Resp
vào Filter    │ Valid │ (Query DB: 15ms)       │ service khác(500ms)│ + ghi socket    │ xong
              │ (10ms)│                        │                    │ (125ms)         │
              │       │                        │                    │                 │
EntityManager │       │◄──────►│ (15ms)        │ (Đã đóng!)         │ (Đã đóng!)      │
HikariCP Conn │       ██████████               │                    │                 │ (15ms!)
                      ▲        ▲
                 Mượn conn   Trả ngay về pool cho request khác dùng!
```

**3 lý do chí mạng phải tắt OSIV (`open-in-view: false`):**
1. **Cạn kiệt Connection Pool (HikariCP Pool Starvation):** Với pool size = 20, nếu mỗi request giữ connection 630ms thay vì 15ms → throughput tối đa tụt từ ~1.300 req/s xuống còn **31 req/s**! Đặc biệt khi dự án bật **Java 21 Virtual Threads**, hàng nghìn request xếp hàng chờ 20 connection → lỗi `SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms`.
2. **Che giấu lỗi N+1 ở giai đoạn Dev:** Khi OSIV = `true`, Jackson serializing Entity thành JSON ở tầng Controller lẳng lặng gọi getter của quan hệ `LAZY` → âm thầm bắn hàng trăm câu SQL ngoài transaction (mỗi câu chạy ở chế độ auto-commit!). Tắt OSIV giúp **fail-fast**: hễ quên fetch dữ liệu cần thiết là nổ `LazyInitializationException` ngay trên máy dev/integration test để sửa dứt điểm!
3. **Mất kiểm soát Transaction Boundary:** Không bao giờ nên có câu SQL nào chạy ở tầng Controller/View.

> **Điểm cộng quan sát thực tế trong `cinema-booking`:**  
> Hãy nhìn `ShowtimeService.create()` (dòng 78–107): dù đã tắt OSIV, dòng 83 lại gọi `movieCatalogGateway.getMovieOrThrow(req.movieId())` (HTTP Feign call tới `movie-service` với timeout tối đa 3 giây!) **bên trong `@Transactional`** sau dòng 80 đã query DB! Trong phỏng vấn, nếu bị hỏi "Tắt OSIV rồi có còn cách nào làm cạn HikariCP pool không?", bạn hãy chỉ ngay lỗi này: **gọi HTTP/gRPC/Redis chậm bên trong `@Transactional` cũng giữ DB connection lâu hệt như OSIV!** Cách sửa: đẩy lời gọi `movieCatalogGateway` ra **trước** khi vào transaction (dùng `TransactionTemplate` hoặc tách service).

### 4.3. Kết hợp DTO Projection (`record`) khi tắt OSIV

Khi `open-in-view: false`, bạn **KHÔNG BAO GIỜ trả trực tiếp `@Entity` ra Controller**, mà luôn chuyển sang **DTO (`record`)** theo 2 cấp độ:

#### Cấp độ 1: Map Entity → `record` DTO bên trong `@Transactional(readOnly = true)` (như `ShowtimeDto`)

Trích `cinema-service/.../api/ShowtimeDto.java` (dòng 8–39):

```java
public record ShowtimeDto(
        Long id, Long movieId, String movieTitle, String posterUrl,
        Long cinemaId, String cinemaName, Long hallId, String hallName,
        Instant startTime, Instant endTime, BigDecimal basePrice, boolean hot
) {
    public static ShowtimeDto from(Showtime showtime) {
        var hall = showtime.getHall();     // Đã được JOIN FETCH trong ShowtimeRepository!
        var cinema = hall.getCinema();     // Không bắn thêm SQL, không LazyInitializationException!
        return new ShowtimeDto(showtime.getId(), ..., cinema.getName(), hall.getId(), hall.getName(), ...);
    }
}
```

#### Cấp độ 2: Direct DTO Projection ngay trong SQL (nhanh nhất cho màn hình chỉ đọc!)

Khi một bảng có 25 cột (gồm cả `TEXT` dài như `Movie.description`), nhưng màn hình danh sách chỉ cần 3 cột → **không cần kéo Entity vào Persistence Context làm gì!** Hãy dùng **Interface-based Projection** (như `BookingRepository.java` dòng 40–41 & 62–66) hoặc **Class/Record Constructor Projection**:

```java
// Cách 2a: Interface Projection (đang dùng thật ở BookingRepository.java:40-41, 62-66)
@Query("SELECT b.status AS status, COUNT(b) AS count FROM Booking b GROUP BY b.status")
List<StatusCountProjection> countGroupedByStatus();

interface StatusCountProjection {
    BookingStatus getStatus();
    long getCount();
}

// Cách 2b: JPQL Constructor Expression với Java record (Hibernate 6+ không cần full package nếu dùng Spring Data)
@Query("""
        SELECT new com.cinema.cinema.api.ShowtimeDto(
            s.id, s.movieId, s.movieTitle, s.posterUrl,
            c.id, c.name, h.id, h.name,
            s.startTime, s.endTime, s.basePrice, s.hot
        )
        FROM Showtime s JOIN s.hall h JOIN h.cinema c
        WHERE s.id = :id
        """)
Optional<ShowtimeDto> findDtoById(@Param("id") Long id);
```

**3 lợi ích vượt trội của Direct DTO Projection:**
1. **Chỉ `SELECT` đúng các cột cần thiết** (giảm I/O đĩa PostgreSQL và băng thông mạng).
2. **Bỏ qua hoàn toàn Persistence Context:** Không tạo Proxy, không tạo Dirty Checking snapshot → giảm áp lực GC trên JVM.
3. **Miễn nhiễm tuyệt đối với `LazyInitializationException`** vì trả ra `record` bất biến (immutable), không dính dáng gì đến Hibernate Session.

---

## 5. Bài tập Đọc Code Tìm Bug & 12 Câu hỏi Phỏng vấn Thực chiến

### 5.1. Bài tập đọc code tìm bug (3 tình huống thực tế)

Hãy tự đọc và tìm **tất cả** các lỗi trong 3 đoạn code dưới đây trước khi mở lời giải!

#### Bài tập 1: Entity + Lombok + `HashSet`

```java
@Entity
@Data
@Table(name = "hall")
public class Hall {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "cinema_id")
    private Cinema cinema;

    @OneToMany(mappedBy = "hall", cascade = CascadeType.ALL)
    private List<Seat> seats = new ArrayList<>();

    private String name;
}

// Trong Service:
@Transactional
public void testHall(Cinema cinema) {
    Set<Hall> halls = new HashSet<>();
    Hall h = new Hall();
    h.setName("IMAX 1");
    h.setCinema(cinema);
    halls.add(h);

    hallRepository.save(h);
    log.info("Contains saved hall? {} | {}", halls.contains(h), h);
}
```

<details>
<summary>👉 Xem lời giải chi tiết Bài tập 1 (4 lỗi nghiêm trọng)</summary>

1. **`@Data` sinh `@EqualsAndHashCode` dựa trên mọi field (kể cả `id`):** Lúc `halls.add(h)`, `id` đang là `null` → `h` rơi vào bucket `hash(null, ...)`. Sau `hallRepository.save(h)`, PostgreSQL `IDENTITY` sinh `id = 1L` → `h.hashCode()` thay đổi! Khi gọi `halls.contains(h)`, kết quả trả về **`false`** dù chính object `h` đang nằm trong `HashSet`!
2. **`@Data` sinh `@ToString` đụng vào quan hệ `LAZY` (`seats`):** Dòng `log.info("... {}", h)` gọi `h.toString()` → chạm vào `seats` (trigger query load toàn bộ ghế) và nếu `Seat` cũng dùng `@Data` → `Hall.toString()` ↔ `Seat.toString()` gây **`StackOverflowError`**!
3. **`@ManyToOne` thiếu `fetch = FetchType.LAZY`:** Mặc định của `@ManyToOne` là `FetchType.EAGER`, mỗi lần query danh sách `Hall` sẽ bắn N+1 query load `Cinema`.
4. **Hiệu ứng phụ của `cascade = CascadeType.ALL` không có `orphanRemoval` (nếu có nghiệp vụ xóa ghế khỏi list):** Không phải bug bắt buộc nhưng cần cân nhắc: nếu muốn gỡ ghế khỏi `h.getSeats().remove(seat)` tự xóa trong DB thì thiếu `orphanRemoval = true`.

</details>

---

#### Bài tập 2: Phân trang Admin Bookings & Tắt OSIV

```java
// Repository:
public interface BookingRepository extends JpaRepository<Booking, UUID> {
    @EntityGraph(attributePaths = "seats")
    Page<Booking> findByStatus(BookingStatus status, Pageable pageable);
}

// Controller:
@GetMapping("/admin/bookings")
public Page<Booking> listBookings(@RequestParam BookingStatus status, Pageable pageable) {
    return bookingService.findByStatus(status, pageable);
}

// Service:
@Transactional(readOnly = true)
public Page<Booking> findByStatus(BookingStatus status, Pageable pageable) {
    return bookingRepository.findByStatus(status, pageable);
}
```

<details>
<summary>👉 Xem lời giải chi tiết Bài tập 2 (3 lỗi chết người)</summary>

1. **Bẫy `HHH90003004` (In-Memory Pagination → OOM):** `@EntityGraph(attributePaths = "seats")` (là `@OneToMany`) đi kèm `Pageable`. Hibernate sẽ bỏ `LIMIT`/`OFFSET`, kéo **toàn bộ** booking có trạng thái đó + toàn bộ ghế vào RAM JVM để cắt trang!  
   **Cách sửa:** Bỏ `@EntityGraph` khỏi `findByStatus`, dùng `@BatchSize(size = 50)` trên `Booking.seats` (hoặc 2-step query lấy ID trước).
2. **Trả thẳng `@Entity` (`Page<Booking>`) ra Controller:**
   - Lộ cấu trúc bảng DB nội bộ (`version`, `userEmail`, ...).
   - Nếu sau này bỏ `@EntityGraph` và `spring.jpa.open-in-view: false`, Jackson serialize `Booking` gọi `getSeats()` ở tầng Controller (sau khi `@Transactional` đã đóng!) → nổ ngay **`LazyInitializationException`**!
   - Thậm chí nếu `BookingSeat` có `getBooking()`, Jackson còn dính **infinite JSON recursion** (vòng lặp vô tận) trừ khi có `@JsonIgnore`.  
   **Cách sửa:** Map sang `Page<BookingDto>` **bên trong** `@Transactional(readOnly = true)` của `BookingService`.
3. **Không giới hạn `pageable.getPageSize()`:** Client truyền `?size=100000` có thể làm quá tải DB/RAM — nên cấu hình `spring.data.web.pageable.max-page-size: 100`.

</details>

---

#### Bài tập 3: Criteria `Specification` + Dirty Checking ngoài ý muốn

```java
// Repository:
static Specification<Showtime> byCinema(Long cinemaId) {
    return (root, query, cb) -> {
        root.fetch("hall", JoinType.INNER).fetch("cinema", JoinType.INNER);
        Join<?, ?> hall = root.join("hall", JoinType.INNER);
        return cb.equal(hall.get("cinema").get("id"), cinemaId);
    };
}

// Service:
@Transactional
public ShowtimeDto previewDiscountedPrice(Long showtimeId, BigDecimal discountPercent) {
    Showtime s = showtimeRepository.findByIdWithHallAndCinema(showtimeId).orElseThrow();
    BigDecimal discounted = s.getBasePrice().multiply(BigDecimal.ONE.subtract(discountPercent));
    s.setBasePrice(discounted); // Chỉ muốn hiển thị giá giảm cho user xem thử, KHÔNG gọi save()!
    return ShowtimeDto.from(s);
}
```

<details>
<summary>👉 Xem lời giải chi tiết Bài tập 3 (3 lỗi tinh vi)</summary>

1. **Crash khi dùng `byCinema` với `Pageable` / `count()`:** Thiếu kiểm tra `if (Long.class != query.getResultType() && long.class != query.getResultType())` trước khi gọi `root.fetch(...)`. Khi Spring Data chạy câu `COUNT(s)`, Hibernate sẽ ném `SemanticException` ngay lập tức!
2. **Sinh trùng 2 lần `INNER JOIN hall`:** Vừa gọi `root.fetch("hall")` vừa gọi `root.join("hall")` tạo ra 2 join thừa tới bảng `hall`. Phải ép kiểu `Join<?, ?> hall = (Join<?, ?>) hallFetch;` như trong `ShowtimeRepository.java:39`.
3. **Bug sửa dữ liệu DB ngoài ý muốn do Dirty Checking!** Trong `previewDiscountedPrice`, method đang có `@Transactional` (readWrite). Dù developer **không gọi `save()`**, dòng `s.setBasePrice(discounted)` đã thay đổi entity đang `Managed` → cuối method Hibernate Dirty Checking tự động bắn **`UPDATE showtime SET base_price = ? WHERE id = ?`**, làm giảm vĩnh viễn giá vé trong DB!  
   **Cách sửa:** Đổi sang `@Transactional(readOnly = true)` và **không mutate Entity** — truyền `discounted` thẳng vào constructor của `ShowtimeDto`.

</details>

---

### 5.2. 12 Câu hỏi Phỏng vấn Thực chiến (Chuẩn 2 năm kinh nghiệm Backend Spring Boot)

#### Câu 1: Phân biệt JPA, Hibernate và Spring Data JPA?
> **Trả lời chuẩn:** **JPA** (`jakarta.persistence`) chỉ là bản đặc tả (interface + annotation chuẩn). **Hibernate** là thư viện hiện thực (implementation) của JPA, đảm nhiệm Persistence Context, Dirty Checking, tạo SQL và Proxy. **Spring Data JPA** là tầng trừu tượng nằm trên JPA giúp loại bỏ boilerplate CRUD qua `JpaRepository`, derived query và `Specification`.

#### Câu 2: Persistence Context (L1 Cache) tồn tại trong bao lâu? Làm sao chia sẻ cache giữa nhiều request?
> **Trả lời chuẩn:** L1 Cache gắn liền với vòng đời của một `EntityManager` / Hibernate `Session` — khi `open-in-view: false`, nó sống đúng bằng vòng đời một `@Transactional` (1 request/transaction riêng biệt) và **không share** giữa các user. Để share cache giữa các request hoặc giữa nhiều pod microservices, dùng **Redis** (Cache-Aside như `movie-service`) hoặc Hibernate Second-Level Cache (L2 Cache với Redisson/Ehcache, nhưng trong kiến trúc microservices Redis ở tầng application thường dễ kiểm soát invalidation hơn).

#### Câu 3: Khi nào phải gọi `save()` và khi nào không cần gọi `save()` trong Spring Data JPA?
> **Trả lời chuẩn:**
> - **Cần gọi `save()`:** Khi entity đang ở trạng thái **`Transient`** (mới tạo mới cần `INSERT`) hoặc **`Detached`** (tách ra từ transaction trước cần `merge()`).
> - **Không cần gọi `save()`:** Khi entity đã được load trong cùng `@Transactional` (đang là **`Managed`**). Mọi thay đổi field sẽ tự động được Hibernate phát hiện qua **Dirty Checking** và bắn `UPDATE` khi flush/commit.

#### Câu 4: Khác nhau giữa `flush()` và `commit()`?
> **Trả lời chuẩn:** `flush()` chỉ đẩy các câu SQL (`INSERT`/`UPDATE`/`DELETE`) từ Persistence Context xuống DB trong transaction hiện tại — chưa bền vững, nếu sau đó có exception vẫn bị **rollback**. `commit()` thực hiện `flush()` rồi gửi lệnh `COMMIT` kết thúc transaction và ghi bền vững dữ liệu để các transaction khác thấy được.

#### Câu 5: `FetchType` mặc định của `@ManyToOne`, `@OneToOne`, `@OneToMany`, `@ManyToMany` là gì? Tại sao nên luôn đặt `LAZY`?
> **Trả lời chuẩn:** Các quan hệ kết thúc bằng `ToOne` (`@ManyToOne`, `@OneToOne`) mặc định là **`EAGER`**; các quan hệ `ToMany` mặc định là **`LAZY`**. Ta nên đặt tất cả là **`LAZY`** (như `Hall`, `Showtime`, `Seat`, `BookingSeat` trong `cinema-booking`), vì `EAGER` ép load dữ liệu ngay cả khi không dùng và gây N+1 ngầm khi chạy JPQL/Criteria query. Khi nào cần dữ liệu liên quan thì chủ động fetch theo từng use case bằng `JOIN FETCH`, `@EntityGraph`, `@BatchSize` hoặc DTO projection.

#### Câu 6: Tại sao không nên dùng `@Data` hoặc `@EqualsAndHashCode` mặc định của Lombok trên `@Entity`?
> **Trả lời chuẩn:** 3 lý do chính: (1) `@ToString` chạm vào quan hệ `LAZY` gây N+1, `LazyInitializationException`, hoặc `StackOverflowError` với quan hệ 2 chiều; (2) `@EqualsAndHashCode` mặc định dựa trên `id` (và mọi field) làm đổi `hashCode()` sau khi `persist()` (`id` đổi từ `null` sang số), khiến `HashSet`/`HashMap` mất phần tử; (3) đọc trực tiếp field trên ByteBuddy Proxy (vốn là `null`) làm `equals()` trả sai. Thay vào đó chỉ dùng `@Getter`/`@Setter` (hoặc không dùng Lombok cho Aggregate Root như `Booking`).

#### Câu 7: `LazyInitializationException` xảy ra khi nào và các cách fix chuẩn?
> **Trả lời chuẩn:** Xảy ra khi code truy cập vào một Proxy hoặc `PersistentCollection` (`LAZY`) chưa được khởi tạo **sau khi Hibernate Session đã đóng** (thường ở tầng Controller/JSON serialization khi `open-in-view: false`).  
> **Cách fix chuẩn (TUYỆT ĐỐI KHÔNG fix bằng cách bật `open-in-view: true` hay đổi sang `EAGER`!):**
> 1. Dùng `JOIN FETCH` hoặc `@EntityGraph` ở Repository cho query đó.
> 2. Map Entity sang **DTO `record`** ngay bên trong `@Transactional(readOnly = true)` của Service.
> 3. Hoặc dùng **Direct DTO Projection** (`SELECT new ...`) ngay từ DB.

#### Câu 8: Làm sao phát hiện và giải quyết triệt để lỗi N+1 Query trong dự án thật?
> **Trả lời chuẩn:**
> - **Phát hiện:** Bật `spring.jpa.show-sql` / `logging.level.org.hibernate.SQL: DEBUG` ở môi trường dev, hoặc tích hợp **datasource-proxy / P6Spy / Hibernate Statistics** (`hibernate.generate_statistics=true`) vào integration test để assert số lượng SQL query (`assertQueryCount <= 2`) — bắt N+1 tự động trên CI!
> - **Giải quyết:** Chọn đúng 1 trong 4 vũ khí: `JOIN FETCH` (JPQL đơn giản, `@ManyToOne`), `Specification root.fetch` (filter động, nhớ check `query.getResultType()`), `@EntityGraph` (derived query không phân trang), hoặc `@BatchSize` (phân trang `@OneToMany` và nhiều collection).

#### Câu 9: `MultipleBagFetchException` là gì? Nguyên nhân và cách xử lý?
> **Trả lời chuẩn:** Xảy ra khi `JOIN FETCH` đồng thời từ 2 collection `List` không có `@OrderColumn` (Hibernate gọi là `Bag`) trở lên trong cùng 1 query, vừa gây tích Đề-các (Cartesian product) vừa khiến Hibernate không phân biệt được phần tử trùng lặp thật hay do JOIN.  
> **Cách xử lý tốt nhất:** Không fetch cùng lúc nhiều collection — dùng `@BatchSize` trên từng collection (như `Movie.genres` & `Movie.cast`), hoặc tách thành 2 câu query `JOIN FETCH` nối tiếp trong cùng 1 transaction để L1 Cache tự ghép.

#### Câu 10: Chuyện gì xảy ra khi dùng `Pageable` chung với `JOIN FETCH` / `@EntityGraph` trên `@OneToMany`?
> **Trả lời chuẩn:** Hibernate không thể áp `LIMIT`/`OFFSET` ở SQL (vì sẽ cắt nhầm dòng con thay vì dòng cha), nên nó bỏ `LIMIT`/`OFFSET`, in cảnh báo **`HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory`**, kéo **toàn bộ bảng** vào RAM JVM rồi cắt trang bằng tay → nguy cơ **OOM** cực cao!  
> **Cách sửa:** (1) Bỏ `JOIN FETCH` và dùng `@BatchSize` (như `BookingRepository.findByStatus` + `Booking.seats`), hoặc (2) **2-step query**: câu 1 phân trang chỉ `SELECT b.id` có `LIMIT/OFFSET`, câu 2 `JOIN FETCH ... WHERE b.id IN :ids`.

#### Câu 11: Tại sao trong mọi hệ thống Production đều đặt `spring.jpa.open-in-view: false`?
> **Trả lời chuẩn:** Mặc định `true` (OSIV) giữ Hibernate Session và **HikariCP DB connection** sống xuyên suốt toàn bộ vòng đời HTTP request — bao gồm cả lúc gọi downstream API/gRPC và serialize JSON. Khi traffic tăng cao (đặc biệt với Java 21 Virtual Threads), connection pool nhanh chóng cạn kiệt gây timeout dây chuyền. Tắt OSIV giúp trả DB connection ngay khi rời `@Transactional` và ép phát hiện sớm lỗi `LAZY` / N+1 ngay từ giai đoạn dev.

#### Câu 12: Tại sao `@Transactional(readOnly = true)` giúp tăng hiệu năng rõ rệt với JPA/Hibernate?
> **Trả lời chuẩn:** Nó mang lại 3 lợi ích đồng thời:
> 1. **Tầng Hibernate:** Đổi `FlushMode` thành `MANUAL` và **không tạo `loadedState` snapshot** trong Persistence Context → tiết kiệm RAM và bỏ qua hoàn toàn chi phí Dirty Checking lúc kết thúc transaction.
> 2. **Tầng JDBC/Database:** Gửi hint `connection.setReadOnly(true)` cho driver/PostgreSQL giúp tối ưu transaction read-only.
> 3. **Tầng kiến trúc (Read/Write Splitting):** Cho phép `AbstractRoutingDataSource` tự động định tuyến các transaction `readOnly = true` sang **Read Replica** thay vì dồn tải vào Primary DB.
