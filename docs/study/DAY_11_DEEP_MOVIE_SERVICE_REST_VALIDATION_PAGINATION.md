# NGÀY 11 — Giải Phẫu Toàn Bộ `movie-service`: Clean REST API, Bean Validation, `@ElementCollection`, `PagedModel` & DTO Mapping

> **Thời lượng đọc & nghiền ngẫm:** Trọn **1 ngày (5 – 7 tiếng)** — chia làm 4 block (~1.5 tiếng/block).
> **Mục tiêu:** Dùng `movie-service` làm **mẫu chuẩn (reference implementation)** cho một microservice Spring Boot 3.4 thực chiến: thiết kế gói kiến trúc sạch, RESTful HTTP chuẩn, Bean Validation lồng nhau, JPA `@ElementCollection` & bẫy Lombok `@Builder.Default`, phân trang `VIA_DTO` của Spring Data mới, phân quyền `@PreAuthorize`, và **tự review ra 2 điểm có thể tối ưu thêm trong chính `MovieService.java`**!
>
> **Các file trong repo mở đọc song song:**
> - `movie-service/src/main/java/com/cinema/movie/api/MovieController.java`
> - `movie-service/src/main/java/com/cinema/movie/api/MovieRequest.java` & `MovieDto.java`
> - `movie-service/src/main/java/com/cinema/movie/application/MovieService.java`
> - `movie-service/src/main/java/com/cinema/movie/domain/Movie.java` & `MovieStatus.java`
> - `movie-service/src/main/java/com/cinema/movie/config/WebConfig.java`
> - `common-lib/src/main/java/com/cinema/common/web/GlobalExceptionHandler.java`

---

## Lịch học gợi ý trong ngày
- **Block 1 (1.5 tiếng):** Chương 1 & 2 — Kiến trúc gói Hexagonal-lite, tiêm `Optional<Bean>` cho Adapter & Thiết kế RESTful API chuẩn trong `MovieController`.
- **Block 2 (1.5 tiếng):** Chương 3 & 4 — Bean Validation chuyên sâu (`@NotNull`/`@NotEmpty`/`@NotBlank`, Container Element Validation, `@Valid` vs `@Validated`) & Phân trang `PageSerializationMode.VIA_DTO` + chống DoS `size`.
- **Block 3 (1.5 tiếng):** Chương 5 & 6 — Giải phẫu `Movie.java` (`@ElementCollection`, `@OrderColumn`, `@BatchSize`, `@Builder.Default`, `EnumType.STRING`, `@PrePersist`) & DTO Mapping (`MovieDto` vs MapStruct).
- **Block 4 (1.5 tiếng):** Chương 7 & 8 — **2 góc Code Review nâng cao trên `MovieService.java`**, 3 Bài tập đọc code bắt lỗi (có đáp án ẩn) & 12 Câu hỏi phỏng vấn chốt Ngày 11.

---

# CHƯƠNG 1: Kiến Trúc Gói Hexagonal-Lite & Tiêm `Optional<Adapter>`

## 1.1 Cấu trúc thư mục của `movie-service` (áp dụng đồng nhất cho cả 6 service)
```text
com.cinema.movie/
├── api/                 <-- Cửa vào HTTP: Controller + Request/Response DTO (record)
├── application/         <-- Use-case & Điều phối nghiệp vụ: MovieService, MovieCacheService
├── domain/              <-- Lõi nghiệp vụ: Entity Movie, Enum MovieStatus, MovieChangedEvent
├── infrastructure/      <-- Công nghệ bên ngoài:
│   ├── persistence/         PostgreSQL (MovieRepository)
│   ├── cache/               Redis (MovieCacheConfig, JitteredTtlFunction)
│   └── search/              Elasticsearch (MovieSearchAdapter, ElasticsearchMovieSearchAdapter)
└── config/              <-- Cấu hình Spring: WebConfig (OpenAPI, Pagination)
```

### Tại sao tách gói theo vai trò (`api / application / domain / infrastructure`) tốt hơn kiểu cũ (`controller / service / repository / model`)?
1. **Cô lập hạ tầng (Port & Adapter):** Nhìn `MovieService.java` dòng 32:
   ```java
   private final Optional<MovieSearchAdapter> searchAdapter;
   ```
   `MovieService` **không phụ thuộc trực tiếp vào `ElasticsearchOperations` hay `MovieSearchRepository`**! Nó chỉ nói chuyện với interface **`MovieSearchAdapter`** (Port).
   - Nếu mai này đổi Elasticsearch sang OpenSearch hoặc Meilisearch → chỉ cần viết 1 Adapter mới trong `infrastructure/search/`, **không sửa 1 dòng nào trong `MovieService`!**
2. **Kỹ thuật tiêm `Optional<Bean>` của Spring DI (cực hay khi đi phỏng vấn!):**
   - Trong `application.yml`, khi tắt `ES_ENABLED=false`, class `ElasticsearchMovieSearchAdapter` (gắn `@ConditionalOnProperty("app.elasticsearch.enabled")`) sẽ **không được tạo Bean**.
   - Nếu `MovieService` tiêm thẳng `MovieSearchAdapter searchAdapter` → lúc khởi động app sẽ **CRASH** với `NoSuchBeanDefinitionException`!
   - Khi tiêm **`Optional<MovieSearchAdapter>`** (hoặc `ObjectProvider<T>`):
     - Có Bean → `Optional.of(adapter)` → dùng Elasticsearch.
     - Không có Bean → `Optional.empty()` → `MovieService.search()` tự động đi nhánh `else`, chạy PostgreSQL `ILIKE` êm ru!

---

# CHƯƠNG 2: Thiết Kế RESTful API Chuẩn Mực Trong `MovieController.java`

Mở `MovieController.java` và kiểm tra 6 tiêu chuẩn của một REST API đi làm:

## 2.1 HTTP Method, URI & Status Code chuẩn
| Thao tác | Method & Path | HTTP Status trả về | Ghi chú thiết kế |
|---|---|---|---|
| Lấy danh sách + lọc | `GET /api/movies?status=&genre=&page=0&size=12` | `200 OK` | Danh từ số nhiều `/movies`, không dùng động từ `/getAllMovies`! |
| Xem chi tiết | `GET /api/movies/{id}` | `200 OK` / `404 Not Found` | `404` chuẩn RFC 7807 `ProblemDetail` |
| Tìm kiếm | `GET /api/movies/search?q=Mai` | `200 OK` | Trả mảng rỗng `[]` nếu không thấy, KHÔNG trả `404`! |
| Tạo mới (ADMIN) | `POST /api/movies` | **`201 Created`** (`@ResponseStatus`) | Không trả `200` chung chung cho tạo mới! |
| Cập nhật toàn bộ | `PUT /api/movies/{id}` | `200 OK` / `404 Not Found` | `PUT` = thay thế toàn bộ resource (idempotent); cập nhật 1 phần dùng `PATCH` (như `PATCH /api/showtimes/{id}/hot` ở `cinema-service`) |
| Xóa (ADMIN) | `DELETE /api/movies/{id}` | **`204 No Content`** (`void`) | Không có response body |

## 2.2 Idempotent & Safe Methods (Câu hỏi lý thuyết REST rất hay hỏi!)
- **Safe (An toàn — không làm thay đổi dữ liệu trên server):** `GET`, `HEAD`, `OPTIONS`.
- **Idempotent (Gọi 1 lần hay 10 lần đều cho trạng thái cuối cùng giống nhau):** `GET`, `PUT`, `DELETE`.
- **KHÔNG Idempotent:** `POST` (gọi 2 lần sẽ tạo 2 bộ phim / 2 đơn đặt vé — đó là lý do `POST /api/bookings` và `POST /api/payments/.../checkout` phải tự thêm header **`Idempotency-Key`**!).

## 2.3 Phân quyền 2 lớp (Defense in Depth) với `@PreAuthorize`
Nhìn `MovieController.java` dòng 65, 72, 80:
```java
@PostMapping
@ResponseStatus(HttpStatus.CREATED)
@PreAuthorize("hasRole('ADMIN')")
public MovieDto create(@Valid @RequestBody MovieRequest request) { ... }
```
**Luồng kiểm tra quyền chạy qua 3 chặng trước khi vào được hàm `create()`:**
1. **Chặng 1 (`api-gateway`):** Kiểm tra chữ ký JWT bằng JWKS của Keycloak. Không có token → chặn ngay `401 Unauthorized`.
2. **Chặng 2 (`ResourceServerAutoConfiguration` trong `common-lib`):**
   - `GET:/api/movies/**` được `permitAll()` (không cần đăng nhập).
   - `POST /api/movies` **không nằm trong `public-paths`** → bắt buộc có JWT hợp lệ (`401` nếu thiếu).
   - `KeycloakJwtAuthenticationConverter` đọc mảng `realm_access.roles` từ JWT (`["USER", "ADMIN"]`) và chuyển thành `SimpleGrantedAuthority("ROLE_ADMIN")`.
3. **Chặng 3 (`@EnableMethodSecurity` + `@PreAuthorize("hasRole('ADMIN')")`):**
   - Spring Security tự thêm tiền tố `"ROLE_"` vào `'ADMIN'` → kiểm tra user có authority **`ROLE_ADMIN`** không.
   - Nếu là `user1` (chỉ có `ROLE_USER`) → ném `AccessDeniedException` → `GlobalExceptionHandler` trả về **`403 Forbidden`** (phân biệt rõ: **`401` = chưa xác thực/chưa đăng nhập**, **`403` = đã đăng nhập nhưng không đủ quyền!**).

## 2.4 Chống DoS bằng tham số `page` / `size` (`MovieService.java:44-48`)
Nhìn 2 dòng cực tinh tế trong `MovieService.list(...)`:
```java
public Page<MovieDto> list(MovieStatus status, String genre, int page, int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.min(Math.max(1, size), 100);
    return cacheService.loadMoviePage(status, genre, safePage, safeSize).toPage();
}
```
- **Chuyện gì xảy ra nếu thiếu 2 dòng này?**
  - Hacker (hoặc client bug) gửi `GET /api/movies?page=-5&size=9999999`:
    - `page=-5` → nổ `IllegalArgumentException` (`500`).
    - `size=9999999` → kéo toàn bộ bảng DB lên RAM 1 lần → **OOMKilled sập service**!
  - Kẹp chặt `page >= 0` và `1 <= size <= 100` gọi là **Defensive Programming** (và nhớ đồng bộ giới hạn này với Redis cache key để không bị spam tạo 1 triệu key cache khác nhau!).

---

# CHƯƠNG 3: Bean Validation Chuyên Sâu (`MovieRequest.java`)

Mở `MovieRequest.java` (toàn bộ 30 dòng đều là chuẩn sách giáo khoa):
```java
public record MovieRequest(
        @NotBlank @Size(max = 255) String title,
        @NotBlank @Size(max = 5000) String description,
        @Min(1) @Max(600) int durationMinutes,
        @NotEmpty List<@NotBlank @Size(max = 60) String> genres,
        @NotBlank @Size(max = 255) String director,
        @NotEmpty List<@NotBlank @Size(max = 150) String> cast,
        @NotNull LocalDate releaseDate,
        @NotBlank @Size(max = 500) String posterUrl,
        @Size(max = 500) String trailerUrl,
        @NotNull @DecimalMin("0.0") @DecimalMax("10.0") Double rating,
        @NotBlank @Size(max = 20) String ageRating,
        @NotNull MovieStatus status
) {}
```

## 3.1 Phân biệt `@NotNull` vs `@NotEmpty` vs `@NotBlank` ⭐ (Hỏi 80% phỏng vấn Junior–Mid!)

| Giá trị truyền vào | `@NotNull` | `@NotEmpty` | `@NotBlank` *(chỉ cho `CharSequence`/`String`)* |
|---|---|---|---|
| `null` | ❌ Fail | ❌ Fail | ❌ Fail |
| `""` *(chuỗi rỗng / list rỗng)* | ✅ Pass | ❌ Fail | ❌ Fail |
| `"   "` *(chỉ toàn dấu cách!)* | ✅ Pass | ✅ Pass | ❌ **Fail!** (trim xong rỗng) |
| `"Mai"` | ✅ Pass | ✅ Pass | ✅ Pass |

👉 **Quy tắc dùng nhanh:**
- `String` bắt buộc nhập (như `title`, `director`): **luôn dùng `@NotBlank`**.
- `List` / `Set` / `Map` phải có ít nhất 1 phần tử (`genres`, `cast`): dùng **`@NotEmpty`**.
- Object / Enum / Số / Ngày (`LocalDate`, `Double`, `MovieStatus`): dùng **`@NotNull`**.
- Field tùy chọn (`trailerUrl`): chỉ gắn `@Size(max = 500)` — khi truyền `null` thì `@Size` tự **Pass**, chỉ kiểm tra độ dài nếu khác `null`!

## 3.2 Container Element Validation (Validate phần tử bên trong List!)
Chú ý dòng 20 & 22 của `MovieRequest.java`:
```java
@NotEmpty List<@NotBlank @Size(max = 60) String> genres
```
- Nếu chỉ ghi `@NotEmpty List<String> genres`: client gửi `genres: ["   ", ""]` → **vẫn qua lọt** vì list có 2 phần tử!
- Đặt `@NotBlank @Size(max = 60)` **bên trong `<...>`** giúp Hibernate Validator kiểm tra **từng phần tử của List**! Nếu phần tử thứ 0 là `"  "`, lỗi trả ra đúng field `"genres[0]": "must not be blank"`.

## 3.3 Đường đi từ `@Valid` tới JSON `400 Bad Request` (`ProblemDetail`)
1. Request `POST /api/movies` với `{"title": "  ", "durationMinutes": -10, ...}` vào `MovieController.create(@Valid @RequestBody MovieRequest request)`.
2. Spring MVC dùng **Jackson** parse JSON → tạo `MovieRequest` record → chạy **Hibernate Validator** kiểm tra toàn bộ annotation.
3. Thấy vi phạm → **CHƯA kịp chạy vào thân hàm `create()`**, Spring ném **`MethodArgumentNotValidException`**.
4. `GlobalExceptionHandler.handleMethodArgumentNotValid` (trong `common-lib`) bắt lấy, gom toàn bộ `FieldError` vào `Map<String, String> errors` và trả về HTTP **`400 Bad Request`**:
   ```json
   {
     "type": "about:blank",
     "title": "Bad Request",
     "status": 400,
     "detail": "Validation failed",
     "code": "VALIDATION_ERROR",
     "errors": {
       "title": "must not be blank",
       "durationMinutes": "must be greater than or equal to 1"
     },
     "timestamp": "...",
     "correlationId": "..."
   }
   ```
*(Lưu ý nhỏ: nếu bạn dùng `MovieRequest` chứa 1 object lồng bên trong như `AddressDto address`, PHẢI gắn thêm **`@Valid`** lên field `address`, nếu không validator không đi sâu vào trong `AddressDto`!)*

## 3.4 `@Valid` (Jakarta) vs `@Validated` (Spring) — Khác nhau ở đâu?
- **`@Valid`** (`jakarta.validation.Valid`): chuẩn Java, hỗ trợ **nested object validation** (đặt được lên field lồng nhau), **KHÔNG** hỗ trợ Validation Groups.
- **`@Validated`** (`org.springframework.validation.annotation.Validated`): của Spring, hỗ trợ **Validation Groups** (VD `OnCreate.class` bắt buộc `password`, `OnUpdate.class` không bắt buộc) và đặt lên class Controller/Service để validate **`@RequestParam` / `@PathVariable`** (VD `@Min(1) @PathVariable Long id` — nếu vi phạm sẽ ném `ConstraintViolationException` / `HandlerMethodValidationException` ở Spring Boot 3.2+!).

---

# CHƯƠNG 4: Phân Trang `PageSerializationMode.VIA_DTO` Trong Spring Boot 3.3+ (`WebConfig.java`)

Mở `movie-service/src/main/java/com/cinema/movie/config/WebConfig.java`:
```java
@Configuration
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class WebConfig { ... }
```

## Tại sao dòng annotation này cực kỳ quan trọng ở Spring Boot 3.3 / 3.4?
- **Trước đây (mặc định `DIRECT`):** Khi Controller trả thẳng `Page<MovieDto>` (thực chất là class `PageImpl`), Jackson serialize toàn bộ các getter nội bộ của `PageImpl` ra một cục JSON **cồng kềnh và dễ vỡ contract**:
  ```json
  {
    "content": [...],
    "pageable": { "pageNumber": 0, "pageSize": 12, "sort": { "empty": false, "sorted": true, "unsorted": false }, "offset": 0, "paged": true, "unpaged": false },
    "last": true,
    "totalPages": 1,
    "totalElements": 7,
    "first": true,
    "size": 12,
    "number": 0,
    "sort": { "empty": false, "sorted": true, "unsorted": false },
    "numberOfElements": 7,
    "empty": false
  }
  ```
- Từ Spring Boot 3.3+, Spring Data **in cảnh báo WARNING đỏ rực trong log** mỗi khi bạn serialize trực tiếp `PageImpl`:
  `Serializing PageImpl instances as-is is not supported, meaning that there is no guarantee about the stability of the resulting JSON structure!`
- Khi bật **`PageSerializationMode.VIA_DTO`**, Spring tự động bọc `Page<T>` bằng **`PagedModel<T>`** và xuất ra JSON **cực kỳ gọn gàng, ổn định lâu dài** (khớp 100% với `docs/SPEC.md §6` và Frontend TypeScript!):
  ```json
  {
    "content": [ ... ],
    "page": {
      "size": 12,
      "number": 0,
      "totalElements": 7,
      "totalPages": 1
    }
  }
  ```

---

# CHƯƠNG 5: Giải Phẫu Entity `Movie.java` — `@ElementCollection`, `@OrderColumn`, `@Builder.Default` & Enum

Mở `Movie.java` dòng 31–112, có **5 chi tiết JPA/Lombok cực dễ dính bug** nếu không hiểu sâu:

## 5.1 `@ElementCollection` + `@CollectionTable` + `@OrderColumn` + `@BatchSize`
```java
@ElementCollection
@CollectionTable(name = "movie_genre", joinColumns = @JoinColumn(name = "movie_id"))
@Column(name = "genre", nullable = false, length = 60)
@BatchSize(size = 32)
@Builder.Default
private Set<String> genres = new LinkedHashSet<>();

@ElementCollection
@CollectionTable(name = "movie_cast", joinColumns = @JoinColumn(name = "movie_id"))
@OrderColumn(name = "cast_order")
@Column(name = "actor_name", nullable = false, length = 150)
@BatchSize(size = 32)
@Builder.Default
private List<String> cast = new ArrayList<>();
```
1. **`@ElementCollection` dùng khi nào?** Khi dữ liệu con chỉ là **giá trị đơn giản (String/Embeddable)** không có vòng đời độc lập (không cần `GenreEntity` có `id` riêng). Nó tự động lưu sang bảng phụ `movie_genre` và `movie_cast` và tự xóa theo `Movie`.
2. **Tại sao `genres` dùng `LinkedHashSet`, còn `cast` dùng `ArrayList` + `@OrderColumn`?**
   - `genres`: 1 phim không thể có 2 thể loại trùng tên (`Set` loại trùng) + `LinkedHashSet` giữ đúng thứ tự nhập. Trong DB: `PRIMARY KEY (movie_id, genre)`.
   - `cast`: Thứ tự diễn viên rất quan trọng (diễn viên chính đứng đầu, `cast_order = 0, 1, 2...`) → dùng `List` + `@OrderColumn(name = "cast_order")`. Trong DB: `PRIMARY KEY (movie_id, cast_order)`.
3. **Tại sao gắn `@BatchSize(size = 32)` trên CẢ HAI collection?**
   - Vì `Movie` có **2 collection** (`genres` và `cast`). Khi phân trang `GET /api/movies?page=0&size=12`:
     - Nếu `JOIN FETCH` cả `genres` và `cast` cùng phân trang → dính bẫy `HHH90003004` (in-memory pagination) + tích Đề-các!
     - Nhờ `@BatchSize(size = 32)`: Hibernate chạy đúng **3 câu SQL siêu gọn** cho 12 phim (thay vì `1 + 12 + 12 = 25` câu N+1!):
       1. `SELECT * FROM movie ... LIMIT 12`
       2. `SELECT * FROM movie_genre WHERE movie_id IN (1,2,...,12)`
       3. `SELECT * FROM movie_cast WHERE movie_id IN (1,2,...,12)`
4. **Điểm cần cảnh giác của `@ElementCollection` khi `UPDATE`:**
   - Khi bạn gọi `movie.setGenres(new LinkedHashSet<>(...))` (gán 1 tập mới hoàn toàn), Hibernate thường chạy **`DELETE FROM movie_genre WHERE movie_id = ?`** rồi **`INSERT` lại toàn bộ từng dòng**! Với 3–5 thể loại thì hoàn toàn OK, nhưng nếu danh sách có **500 phần tử con hay thay đổi liên tục** thì KHÔNG dùng `@ElementCollection` mà phải tách thành `@Entity` riêng (`@OneToMany`)!

## 5.2 Cái bẫy kinh điển của Lombok `@Builder` — Tại sao phải có `@Builder.Default`?
```java
@Builder.Default
private Set<String> genres = new LinkedHashSet<>();
```
- **Nếu QUÊN `@Builder.Default`:** Khi ai đó gọi `Movie.builder().title("Mai").build()`, Lombok sẽ **phớt lờ giá trị khởi tạo `= new LinkedHashSet<>()`** và gán `genres = null` → ngay sau đó gọi `movie.getGenres()` nổ **`NullPointerException`**!
- Thêm `@Builder.Default` bắt Lombok giữ nguyên giá trị khởi tạo mặc định nếu người gọi builder không truyền `.genres(...)`.

## 5.3 `@Enumerated(EnumType.STRING)` — Cấm dùng mặc định `ORDINAL`!
```java
@Enumerated(EnumType.STRING)
@Column(nullable = false, length = 30)
private MovieStatus status;
```
- Mặc định của JPA là **`EnumType.ORDINAL`**: lưu số thứ tự `0, 1, 2` vào DB (`NOW_SHOWING = 0`, `COMING_SOON = 1`).
- **Thảm họa nếu dùng `ORDINAL`:** Ngày mai ai đó thêm `SNEAK_SHOW` vào **đầu enum** → toàn bộ phim `NOW_SHOWING` trong DB bỗng biến thành `SNEAK_SHOW`, còn `COMING_SOON` biến thành `NOW_SHOWING` → **hỏng sạch dữ liệu!**
- Luôn dùng **`EnumType.STRING`** (`"NOW_SHOWING"`, `"COMING_SOON"`): vừa an toàn khi thêm/đổi thứ tự enum, vừa dễ đọc khi mở DB debug!

## 5.4 `@PrePersist` / `@PreUpdate` vs `@EnableJpaAuditing`
`Movie.java` dòng 96–111 dùng JPA lifecycle callbacks:
- `@PrePersist`: chạy tự động ngay trước `INSERT` → gán `createdAt`, `updatedAt`, mặc định `rating = 0.0`.
- `@PreUpdate`: chạy tự động ngay trước `UPDATE` → cập nhật `updatedAt = Instant.now()`.
- *(Cách thay thế phổ biến khác ở dự án lớn: Spring Data **`@EnableJpaAuditing`** + `@EntityListeners(AuditingEntityListener.class)` kết hợp `@CreatedDate`, `@LastModifiedDate`, `@CreatedBy` — rất tiện khi cần lưu luôn ai là người sửa từ `SecurityContextHolder`!)*

---

# CHƯƠNG 6: DTO Mapping (`MovieDto.java`) & Vì Sao CẤM Trả Thẳng `@Entity` Ra Controller

## 6.1 4 lý do TUYỆT ĐỐI không trả trực tiếp JPA `@Entity` từ `@RestController`
1. **Lộ thông tin nhạy cảm & Mass Assignment:** Trả Entity `User` lỡ lộ `passwordHash`, `salt`, `internalNotes`; nhận Entity làm `@RequestBody` cho phép hacker tự gửi kèm `"role": "ADMIN"`!
2. **Nổ `LazyInitializationException` khi `open-in-view: false`:** Ra khỏi `@Service`, Hibernate Session đã đóng → Jackson serialize Entity đụng vào `movie.getGenres()` (`LAZY`) → nổ `500`!
3. **Vòng lặp JSON vô hạn (`StackOverflowError`):** `Hall` chứa `List<Seat>`, `Seat` lại trỏ ngược `Hall` → Jackson serialize qua lại vô tận!
4. **Vỡ API Contract:** Đổi tên 1 cột trong DB / Entity sẽ làm sập luôn Frontend và Mobile app của khách hàng đang dùng API cũ!

## 6.2 Soi chi tiết tinh tế trong `MovieDto.from(Movie)` (dòng 24–40)
```java
public static MovieDto from(Movie movie) {
    return new MovieDto(
            movie.getId(),
            ...,
            List.copyOf(movie.getGenres()),
            ...,
            List.copyOf(movie.getCast()),
            ...
    );
}
```
Tại sao dùng **`List.copyOf(...)`** thay vì truyền thẳng `new ArrayList<>(...)` hay truyền trực tiếp `movie.getCast()`?
1. **Ép tải dữ liệu LAZY đúng lúc:** Khi `MovieDto.from(movie)` chạy **bên trong `@Transactional`**, `List.copyOf(movie.getGenres())` buộc Hibernate tải sạch tập `PersistentSet` sang một `ImmutableList` thuần Java (tách hoàn toàn khỏi proxy Hibernate!).
2. **An toàn khi lưu vào Redis Cache & Jackson:** Redis JSON serializer không bao giờ bị lỗi với Hibernate `PersistentBag`/`PersistentSet`, và DTO trả về là **bất biến 100%** (không ai sửa nhầm list sau khi tạo).

## 6.3 Static Factory Method (`MovieDto.from(...)`) vs MapStruct vs ModelMapper
| Cách map | Cách chạy | Ưu điểm | Nhược điểm |
|---|---|---|---|
| **Static Factory (`MovieDto.from`)** *(dự án đang dùng)* | Code Java thuần | Rõ ràng 100%, không magic, compile-time safe, debug bước từng dòng cực dễ | Hơi dài tay nếu dự án có 100 Entity lớn |
| **MapStruct** | Annotation Processor sinh code lúc **compile** | Nhanh ngang code viết tay, giảm boilerplate cho dự án lớn | Phải cẩn thận khi kết hợp Lombok annotation processor order |
| **ModelMapper / `BeanUtils.copyProperties`** | Dùng **Reflection lúc runtime** | Viết ngắn | Chậm hơn, lỗi sai tên field **chỉ nổ lúc chạy thật** (không bắt được lúc compile) → **tránh dùng ở dự án mới!** |

---

# CHƯƠNG 7: 2 Góc Code Review Thực Chiến Trên `MovieService.java` ⭐ (Điểm Cộng Senior Khi Phỏng Vấn!)

Nếu bạn mang 2 phát hiện dưới đây ra phân tích khi interviewer hỏi *"Trong code dự án của em, có chỗ nào em thấy vẫn còn điểm có thể cải thiện lên chuẩn Production tải siêu cao không?"* — interviewer sẽ cực kỳ ấn tượng!

### Phát hiện 1: `cacheService.evictMovieAndLists(...)` đang chạy TRƯỚC KHI Transaction DB Commit!
Nhìn `MovieService.java` dòng 125–129 (`update`) và dòng 136–138 (`delete`):
```java
@Transactional
public MovieDto update(Long id, MovieRequest req) {
    ...
    Movie saved = movieRepository.save(movie);
    MovieDto dto = MovieDto.from(saved);
    cacheService.evictMovieAndLists(id); // <-- ĐANG CHẠY BÊN TRONG @Transactional!
    eventPublisher.publishEvent(new MovieChangedEvent(...));
    return dto;
}
```
**Chuyện gì có thể xảy ra ở 2 edge case tải cực cao?**
1. **Edge case A (Transaction Rollback):** Nếu dòng `save()` sau đó bị lỗi constraint lúc `COMMIT` và rollback → DB vẫn giữ dữ liệu cũ, nhưng Redis cache đã bị xóa oan (tốn thêm query nạp lại).
2. **Edge case B (Race Condition giữa Evict và Read trước Commit):**
   - T=1ms: Tx A xóa cache Redis (`evict`), nhưng **chưa COMMIT** xong vào PostgreSQL.
   - T=2ms: Request B đọc `GET /api/movies/1` → thấy cache trống → đọc PostgreSQL (nhờ MVCC, Postgres vẫn trả **dữ liệu CŨ** vì Tx A chưa commit!) → Request B **ghi dữ liệu CŨ vào lại Redis cache**!
   - T=3ms: Tx A `COMMIT` dữ liệu mới vào PostgreSQL → **Redis bị dính dữ liệu CŨ suốt 10 phút TTL!**
- **Cách khắc phục triệt để:** Giống hệt `MovieIndexSyncListener` đã làm cho Elasticsearch — đặt `cacheService.evictMovieAndLists(...)` bên trong **`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`** (chỉ xóa cache **SAU KHI** PostgreSQL đã commit xong dữ liệu mới!).

### Phát hiện 2: `@Transactional(readOnly = true)` bọc ngoài lời gọi Elasticsearch trong `MovieService.search()`
Nhìn `MovieService.java` dòng 62–81:
```java
@Transactional(readOnly = true)
public List<MovieDto> search(String query) {
    ...
    if (searchAdapter.isPresent()) {
        return searchAdapter.get().search(trimmed); // Gọi HTTP sang Elasticsearch (:9200)!
    }
    return movieRepository.searchByKeyword(trimmed)... // Chỉ nhánh fallback mới cần PostgreSQL!
}
```
- **Phân tích:** Với `spring.datasource.hikari.auto-commit=true` (mặc định), khi vào `@Transactional`, `JpaTransactionManager` **mượn ngay 1 connection PostgreSQL từ HikariCP** và gửi `SET TRANSACTION READ ONLY` **TRƯỚC KHI** chạy dòng code đầu tiên!
- Nghĩa là dù `search()` đi nhánh Elasticsearch thành công và **không hề đụng 1 câu SQL nào vào PostgreSQL**, nó vẫn **mượn và giữ 1 connection HikariCP suốt thời gian chờ mạng Elasticsearch** (nếu ES lag 3 giây → 20 user search cùng lúc là nghẽn sạch HikariCP pool 20 connections của `movie-service`!).
- **Cách sửa chuẩn:** Bỏ `@Transactional(readOnly = true)` khỏi `MovieService.search()`, chỉ để `@Transactional(readOnly = true)` ở hàm riêng gọi nhánh fallback DB (hoặc dùng `TransactionTemplate` / tách bean)!

---

# CHƯƠNG 8: 3 Bài Tập Đọc Code Tìm Bug (Có Đáp Án Ẩn) & 12 Câu Phỏng Vấn

## 8.1 Bài tập 1 — Tại sao API vẫn chấp nhận dữ liệu rác?
```java
public record CreateReviewRequest(
        @NotNull String comment,
        @NotEmpty List<String> tags
) {}

@PostMapping("/reviews")
public ReviewDto create(@RequestBody CreateReviewRequest req) {
    return reviewService.create(req);
}
```
**Tìm 3 lỗi Validation trong đoạn code trên!**

<details>
<summary>👉 Xem đáp án Bài tập 1</summary>

1. **Thiếu `@Valid`** trước `@RequestBody CreateReviewRequest req` → toàn bộ annotation trong `CreateReviewRequest` **hoàn toàn không được chạy**!
2. Dùng `@NotNull` cho `String comment` → client gửi `""` hoặc `"   "` vẫn lọt qua! Phải đổi sang **`@NotBlank`**.
3. `List<String> tags` chỉ có `@NotEmpty` → client gửi `["", "   "]` vẫn lọt qua! Phải đổi sang **`@NotEmpty List<@NotBlank String> tags`**.
</details>

---

## 8.2 Bài tập 2 — Tại sao `movie.getGenres().add("Action")` nổ `NullPointerException`?
```java
@Entity
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Movie {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    @ElementCollection
    private Set<String> genres = new LinkedHashSet<>();
}

// Trong test:
Movie m = Movie.builder().title("Mai").build();
m.getGenres().add("Tâm lý"); // 💥 NullPointerException!
```
**Tại sao lại bị `NullPointerException` dù đã khởi tạo `= new LinkedHashSet<>()`?**

<details>
<summary>👉 Xem đáp án Bài tập 2</summary>

- Khi dùng Lombok `@Builder`, nếu không gắn **`@Builder.Default`** lên field đã khởi tạo sẵn, class `MovieBuilder` do Lombok sinh ra sẽ khởi tạo biến tạm `genres = null` và truyền `null` vào constructor khi gọi `.build()`!
- **Cách sửa:** Thêm `@Builder.Default` ngay trên `private Set<String> genres = new LinkedHashSet<>();` (giống dòng 57 trong `Movie.java` thật của dự án!).
</details>

---

## 8.3 Bài tập 3 — Chuyện gì xảy ra khi Frontend gửi `?size=500000` và trả `Page<Movie>`?
```java
@GetMapping
public Page<Movie> list(@RequestParam int page, @RequestParam int size) {
    return movieRepository.findAll(PageRequest.of(page, size));
}
```
**Chỉ ra 4 lỗi nghiêm trọng trong 3 dòng code nhìn có vẻ "rất gọn" này!**

<details>
<summary>👉 Xem đáp án Bài tập 3</summary>

1. **Trả trực tiếp JPA `@Entity` (`Page<Movie>`)** ra Controller: khi `open-in-view: false`, Jackson đụng `genres`/`cast` (`LAZY`) sẽ nổ **`LazyInitializationException` (500)**, đồng thời lộ cấu trúc DB!
2. **Không giới hạn `size` và `page`:** Client gửi `?size=500000` kéo 500k dòng vào RAM gây OOM; gửi `?page=-1` nổ `500`!
3. **Không có `defaultValue`:** Client gọi `GET /api/movies` không truyền `?page=&size=` bị lỗi `400 MissingServletRequestParameterException`.
4. **Thiếu `PageSerializationMode.VIA_DTO`:** Serialize trực tiếp `PageImpl` sinh JSON không ổn định (lộ `pageable`, `sort` nội bộ và cảnh báo đỏ trên Spring Boot 3.3+).
</details>

---

## 8.4 12 Câu Hỏi Phỏng Vấn Chốt Ngày 11

1. **Phân biệt `@NotNull`, `@NotEmpty`, `@NotBlank`? Làm sao validate từng phần tử bên trong `List<String>`?**
   - **Đáp:** `@NotNull` chỉ cấm `null`; `@NotEmpty` cấm `null` & rỗng (dùng cho Collection/Array/String); `@NotBlank` cấm `null`, `""` và `"   "` (chỉ cho String). Validate phần tử list dùng Container Element Validation: `List<@NotBlank @Size(max = 60) String>`.
2. **Khác nhau giữa `@Valid` và `@Validated` trong Spring Boot?**
   - **Đáp:** `@Valid` (Jakarta) hỗ trợ validate object lồng nhau (field-level); `@Validated` (Spring) hỗ trợ Validation Groups (`OnCreate`/`OnUpdate`) và validate tham số method (`@RequestParam`/`@PathVariable`) khi đặt ở mức class.
3. **Phân biệt HTTP `401 Unauthorized` và `403 Forbidden`? Trong `movie-service`, khi nào trả `401`, khi nào trả `403`?**
   - **Đáp:** `401` = chưa xác thực (không có JWT hoặc JWT hết hạn/sai chữ ký). `403` = đã xác thực thành công nhưng không đủ quyền (VD `user1` có `ROLE_USER` gọi `POST /api/movies` yêu cầu `@PreAuthorize("hasRole('ADMIN')")`).
4. **Phân biệt `PUT` và `PATCH`? Trong `cinema-booking`, API nào dùng `PUT`, API nào dùng `PATCH`?**
   - **Đáp:** `PUT` thay thế toàn bộ resource (như `PUT /api/movies/{id}` gửi đủ mọi trường của phim), còn `PATCH` chỉ cập nhật 1 phần nhỏ (như `PATCH /api/showtimes/{id}/hot?value=true`).
5. **Tại sao `GET /api/movies/search?q=xyz` không tìm thấy phim nào lại trả `200 OK` với `[]`, trong khi `GET /api/movies/999` lại trả `404 Not Found`?**
   - **Đáp:** Với resource đơn lẻ theo ID (`/movies/999`), không tồn tại là `404`. Với truy vấn tập hợp/tìm kiếm (`/movies/search`), truy vấn thực thi hợp lệ và tập kết quả là rỗng `[]` → trả `200 OK`.
6. **Tại sao Spring Boot 3.3+ khuyên dùng `@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)`?**
   - **Đáp:** Tránh serialize trực tiếp `PageImpl` (lộ các field nội bộ có thể thay đổi giữa các phiên bản Spring Data) và chuẩn hóa cấu trúc JSON gọn ổn định `{ content: [...], page: { size, number, totalElements, totalPages } }`.
7. **Tại sao không được trả trực tiếp JPA `@Entity` ra khỏi `@RestController`?**
   - **Đáp:** 4 lý do: bảo mật (lộ cột nhạy cảm / mass assignment), tránh `LazyInitializationException` khi `open-in-view: false`, tránh vòng lặp JSON vô hạn (`StackOverflowError`), và tách biệt API Contract khỏi Database Schema.
8. **So sánh MapStruct và ModelMapper — bạn chọn cái nào và tại sao?**
   - **Đáp:** Chọn code viết tay (`MovieDto.from(...)`) cho service nhỏ/vừa hoặc **MapStruct** cho dự án lớn vì cả hai đều kiểm tra lỗi lúc **compile** và không dùng Reflection chậm chạp lúc runtime như ModelMapper.
9. **Tại sao phải dùng `@Enumerated(EnumType.STRING)` thay vì mặc định `ORDINAL`?**
   - **Đáp:** `ORDINAL` lưu số thứ tự `0, 1, 2` — nếu ai đó chèn hoặc đảo vị trí giá trị enum trong code Java sẽ làm **sai lệch ý nghĩa toàn bộ dữ liệu cũ trong DB**!
10. **`@ElementCollection` khác gì `@OneToMany`? Khi nào KHÔNG nên dùng `@ElementCollection`?**
    - **Đáp:** `@ElementCollection` dành cho các giá trị đơn giản không có ID/vòng đời riêng (như `genres`, `cast`), không query độc lập được và hay xóa-chèn lại toàn bộ khi update. Nếu danh sách lớn, hay sửa từng phần tử lẻ, hoặc cần tham chiếu từ bảng khác thì phải tách thành `@Entity` riêng với `@OneToMany`.
11. **Làm sao `MovieService` vẫn khởi động được khi tắt Elasticsearch (`ES_ENABLED=false`) mà không bị lỗi `NoSuchBeanDefinitionException`?**
    - **Đáp:** `MovieService` tiêm **`Optional<MovieSearchAdapter>`** (Port/Adapter pattern). Khi `ES_ENABLED=false`, `@ConditionalOnProperty` không tạo `ElasticsearchMovieSearchAdapter` → Spring tự tiêm `Optional.empty()` → `MovieService` tự chuyển sang PostgreSQL `ILIKE` fallback.
12. **Nêu 2 điểm bạn có thể tối ưu thêm trong `MovieService.java` nếu hệ thống tăng tải gấp 100 lần?**
    - **Đáp:** (1) Đưa `cacheService.evictMovieAndLists(...)` ra `@TransactionalEventListener(AFTER_COMMIT)` để tránh race condition ghi dữ liệu cũ ngược vào Redis trước khi DB commit; (2) Bỏ `@Transactional(readOnly = true)` khỏi hàm `search()` khi gọi mạng sang Elasticsearch để tránh giữ connection HikariCP trong lúc chờ ES phản hồi!
