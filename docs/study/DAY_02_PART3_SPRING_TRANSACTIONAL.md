# NGÀY 02 — PHẦN 3: SPRING `@Transactional` TOÀN TẬP (UNDER THE HOOD, 7 BẪY CHẾT NGƯỜI & THỰC CHIẾN PHỎNG VẤN)

> **Mục tiêu (~2 giờ đọc sâu & thực hành):** Hiểu tận gốc cách Spring quản lý transaction bằng AOP Proxy và `ThreadLocal`, né sạch 7 cái bẫy làm sập production (từ Self-Invocation đến HikariCP Pool Deadlock), làm chủ 7 mức `Propagation`, và tự tin vượt qua mọi bài test "đọc code đoán COMMIT hay ROLLBACK" trong phỏng vấn Backend Java/Spring Boot 2 năm kinh nghiệm.
>
> **Dự án tham chiếu:** `cinema-booking` (Spring Boot 3, JPA/Hibernate + JDBC `JdbcTemplate`, PostgreSQL, Redis, Kafka Outbox, Elasticsearch).

---

## MỤC LỤC

1. [Cách Spring vận hành `@Transactional` bên dưới (Under the Hood)](#1-cách-spring-vận-hành-transactional-bên-dưới-under-the-hood)
2. [7 Bẫy Chết Người của `@Transactional` (Code SAI vs Code ĐÚNG từ `cinema-booking`)](#2-7-bẫy-chết-người-của-transactional)
3. [Bảng đầy đủ 7 mức `Propagation` & Tình huống thực tế](#3-bảng-đầy-đủ-7-mức-propagation--tình-huống-thực-tế)
4. [Bài tập thực chiến: Đoán kết quả — DB cuối cùng LƯU hay ROLLBACK? (6 đề)](#4-bài-tập-thực-chiến-đoán-kết-quả--db-cuối-cùng-lưu-hay-rollback)
5. [10 Câu hỏi phỏng vấn nhanh (Quick-Fire Interview Q&A)](#5-10-câu-hỏi-phỏng-vấn-nhanh)

---

## 1. Cách Spring vận hành `@Transactional` bên dưới (Under the Hood)

Nhiều dev 1–2 năm chỉ nhớ mang máng: *"Gắn `@Transactional` là lỗi thì rollback"*. Khi đi phỏng vấn, câu hỏi đầu tiên của interviewer thường là: **"Khi bạn gắn `@Transactional` lên một hàm Service, chính xác chuyện gì xảy ra trước khi dòng code đầu tiên của hàm đó chạy?"**

### 1.1. Ẩn dụ "Người bảo vệ ở cổng" (Spring AOP Proxy)

Hãy tưởng tượng `BookingPersistenceService` thật của bạn là một **két sắt** trong phòng kín. Spring **không bao giờ** đưa thẳng chìa khóa phòng đó cho `BookingService`. Thay vào đó, lúc khởi động app, Spring dựng ra một **anh bảo vệ (Proxy)** đứng chặn trước cửa, mặc đồng phục giống hệt `BookingPersistenceService`.

Mọi bean khác khi `@Autowired` / inject `BookingPersistenceService` đều thực chất đang cầm tham chiếu tới **anh bảo vệ (Proxy)**, chứ không phải object thật (`target`).

```mermaid
sequenceDiagram
    autonumber
    participant Caller as BookingService (Caller)
    participant Proxy as CGLIB Proxy (BookingPersistenceService)
    participant TI as TransactionInterceptor
    participant PTM as PlatformTransactionManager (JPA)
    participant TSM as TransactionSynchronizationManager (ThreadLocal)
    participant Target as BookingPersistenceService (Target thật)
    participant DB as PostgreSQL (HikariCP Conn)

    Caller->>Proxy: persistPendingBooking(...)
    Proxy->>TI: invoke(MethodInvocation)
    TI->>PTM: getTransaction(txAttr)
    PTM->>DB: Mượn 1 Connection từ HikariCP (autocommit = false / BEGIN)
    PTM->>TSM: bindResource(dataSource, connHolder) & setActualTransactionActive(true)
    TI->>Target: Gọi hàm thật persistPendingBooking(...)
    Target->>TSM: JPA Repo & OutboxWriter (JdbcTemplate) cùng lấy Connection từ ThreadLocal!
    Target-->>TI: Return Booking (hoặc throw Exception)
    alt Thành công (không throw hoặc exception không thuộc rollbackFor)
        TI->>PTM: commit(txStatus)
        PTM->>DB: COMMIT
        PTM->>TSM: Trigger TransactionSynchronization.afterCommit()
    else Lỗi (RuntimeException / Error / rollbackFor)
        TI->>PTM: rollback(txStatus)
        PTM->>DB: ROLLBACK
    end
    PTM->>TSM: unbindResource() + clearSynchronization()
    PTM->>DB: Trả Connection về HikariCP Pool
    Proxy-->>Caller: Trả kết quả / ném lại Exception
```

### 1.2. JDK Dynamic Proxy vs CGLIB Proxy

Spring có 2 cơ chế tạo "anh bảo vệ" Proxy:

| Tiêu chí | JDK Dynamic Proxy | CGLIB Proxy (Mặc định trong Spring Boot 2/3) |
|---|---|---|
| **Cơ chế** | Tạo class mới `implements` cùng Interface với target (`java.lang.reflect.Proxy`) | Tạo class con `extends` trực tiếp class target bằng bytecode generation |
| **Yêu cầu** | Target **bắt buộc** phải implement ít nhất 1 Interface | Không cần Interface (`@Service public class BookingPersistenceService`) |
| **Giới hạn chí mạng** | Chỉ proxy được method khai báo trong Interface | **Không thể override** class `final`, method `final`, `private`, `static` |
| **Cấu hình Spring Boot** | Chỉ dùng khi set `spring.aop.proxy-target-class=false` | Mặc định `spring.aop.proxy-target-class=true` |

> **Mẹo phỏng vấn:** Nếu bị hỏi *"Spring Boot mặc định dùng JDK Proxy hay CGLIB?"* → Trả lời ngay: **CGLIB** (`spring.aop.proxy-target-class=true` từ Spring Boot 2.0 trở đi), vì đa số `@Service` hiện đại không viết cặp `FooService` / `FooServiceImpl` nữa.

### 1.3. Bộ ba quyền lực: `TransactionInterceptor`, `PlatformTransactionManager` & `TransactionSynchronizationManager`

1. **`TransactionInterceptor` (AOP Advice):** Chính là lớp vỏ `try / catch / finally` vô hình bọc quanh method của bạn. Nó đọc metadata từ `@Transactional` (`propagation`, `isolation`, `readOnly`, `timeout`, `rollbackFor`), gọi `PlatformTransactionManager` để mở transaction, gọi method thật, rồi quyết định `commit` hay `rollback`.
2. **`PlatformTransactionManager`:** Giao diện chiến lược cho từng công nghệ DB:
   - Dự án chỉ dùng JDBC / MyBatis → `DataSourceTransactionManager`.
   - Dự án dùng Spring Data JPA / Hibernate (như `cinema-booking`) → **`JpaTransactionManager`**. Điểm cực hay của `JpaTransactionManager` là nó **vừa quản lý JPA `EntityManager` vừa bind luôn JDBC `Connection` gốc cho `DataSource`**, nhờ vậy JPA và `JdbcTemplate` **dùng chung một transaction**!
3. **`TransactionSynchronizationManager` (Trái tim dùng `ThreadLocal`):**
   - Bên trong class này là các biến `static final ThreadLocal<...>` (ví dụ `resources`, `synchronizations`, `actualTransactionActive`, `currentTransactionReadOnly`).
   - Khi mở transaction, Spring gắn cặp `(DataSource -> ConnectionHolder)` vào **`ThreadLocal` của Thread hiện tại**.
   - Bất cứ repository hay `JdbcTemplate` nào chạy trên **cùng Thread đó** đều tự động rút đúng cái JDBC Connection đang có `autocommit = false` ra xài.

**Bằng chứng sống ngay trong `cinema-booking` (`OutboxWriter.java` dòng 33–46):**

```java
// common-lib/src/main/java/com/cinema/common/outbox/OutboxWriter.java
public EventEnvelope write(String topic, String eventType, String aggregateId, Object payload) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
        throw new IllegalStateException("OutboxWriter.write must be called inside a transaction");
    }
    EventEnvelope envelope = eventJson.envelope(eventType, aggregateId, payload);
    jdbcTemplate.update(INSERT_SQL,
            envelope.eventId(),
            aggregateId,
            eventType,
            topic,
            eventJson.write(envelope),
            Timestamp.from(envelope.occurredAt()));
    return envelope;
}
```

Hãy nhìn kỹ dòng 34: `TransactionSynchronizationManager.isActualTransactionActive()`!
- Trong `BookingPersistenceService.persistPendingBooking()`, dòng 72 dùng **JPA** (`bookingRepository.saveAndFlush(booking)`), còn dòng 89 dùng **JDBC thuần** (`outboxWriter.write(...)` gọi `jdbcTemplate.update(...)`).
- Tại sao cả 2 công nghệ khác nhau này vẫn đảm bảo **Transactional Outbox** (cùng commit hoặc cùng rollback)? Chính vì `JpaTransactionManager` đã bind JDBC Connection vào `ThreadLocal`, nên `jdbcTemplate` móc đúng Connection đó ra chạy `INSERT INTO outbox_event`.
- Và nếu dev lỡ quên `@Transactional` (hoặc dính bẫy Self-Invocation), `isActualTransactionActive()` trả về `false` → **fail-fast ngay lập tức** thay vì âm thầm ghi outbox ở chế độ `autocommit=true` gây lệch dữ liệu!

### 1.4. Declarative (`@Transactional`) vs Programmatic (`TransactionTemplate`)

Không phải lúc nào `@Transactional` cũng là lựa chọn tốt nhất. Hãy xem `cinema-booking` dùng cả hai cách như thế nào:

| Tiêu chí | Declarative (`@Transactional`) | Programmatic (`TransactionTemplate`) |
|---|---|---|
| **Cơ chế** | AOP Proxy bọc **cả method** | Gọi trực tiếp `PlatformTransactionManager`, **không cần Proxy** |
| **Phạm vi (Granularity)** | Cấp độ Method (dễ ôm nhầm code gọi mạng vào transaction) | Cấp độ **khối code** (mở/đóng chính xác tới từng dòng) |
| **Bẫy Self-Invocation & `private`** | **Có bị dính!** | **Miễn nhiễm hoàn toàn** (chạy được trong hàm `private`!) |
| **Xử lý Exception đặc thù** | Dựa vào `rollbackFor` hoặc tách Bean | Kiểm soát trực tiếp `status.setRollbackOnly()` hoặc `try/catch` ngoài block |
| **Nơi dùng trong `cinema-booking`** | `BookingPersistenceService`, `BookingSagaTxService`, `MovieService`, `PaymentService` | `OutboxRelay` (polling batch), `JdbcIdempotencyStore` (`REQUIRES_NEW`), `IdempotencyService` |

Xem cách `OutboxRelay.java` (dòng 50–60) và `JdbcIdempotencyStore.java` (dòng 46–57) dùng `TransactionTemplate` cực gọn:

```java
// common-lib/.../OutboxRelay.java
@Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:500}")
public void relay() {
    try {
        // Chỉ bao đúng publishBatch() trong transaction, catch lỗi bên ngoài rất sạch!
        Integer published = transactionTemplate.execute(status -> publishBatch());
        if (published != null && published > 0) {
            log.debug("Outbox relay published {} events", published);
        }
    } catch (Exception e) {
        log.warn("Outbox relay failed, will retry: {}", e.getMessage());
    }
}
```

```java
// payment-service/.../JdbcIdempotencyStore.java
public JdbcIdempotencyStore(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
    this.jdbcTemplate = jdbcTemplate;
    this.requiresNewTx = new TransactionTemplate(transactionManager);
    this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
}

@Override
public boolean tryReserve(String key, String userId, String requestHash) {
    Boolean inserted = requiresNewTx.execute(status ->
            jdbcTemplate.update(INSERT_SQL, key, userId, requestHash) == 1);
    return Boolean.TRUE.equals(inserted);
}
```

---

## 2. 7 Bẫy Chết Người của `@Transactional`

Đây là phần **"ăn tiền" nhất** khi đi phỏng vấn và vận hành hệ thống thật. Mỗi bẫy đều có code SAI (điều dev hay viết) và code ĐÚNG trích từ `cinema-booking`.

---

### Bẫy 1: Self-Invocation (`this.method()`) — Bỏ qua Proxy mà không hay biết

**Bản chất:** Khi hàm A trong bean gọi hàm B trong **chính cùng bean đó** (`this.methodB()`), lời gọi đi thẳng vào object thật (`target`), **nhảy qua đầu anh bảo vệ Proxy**. Toàn bộ `@Transactional` trên hàm B trở thành **trang trí cho đẹp** — không mở transaction, không `REQUIRES_NEW`, không `readOnly`!

```text
  Caller ──► [ CGLIB Proxy ] ──► methodA() (không có @Transactional)
                                      │
                                      │ this.methodB()  <-- ĐI THẲNG TRONG TARGET,
                                      ▼                     KHÔNG QUA PROXY!
                                 methodB() (@Transactional BỊ BỎ QUA HOÀN TOÀN!)
```

#### Code SAI (Gộp chung vào `BookingService` hoặc `BookingSagaService`):

```java
@Service
public class BrokenBookingService {
    public BookingDto createBooking(...) {
        // 1. Gọi gRPC showtimeClient, giữ ghế Redis... (không mở TX)
        // 2. Gọi nội bộ hàm có @Transactional -> CHẾT!
        Booking saved = this.persistPendingBooking(...); // ❌ KHÔNG CÓ TRANSACTION!
        return mapper.toDto(saved);
    }

    @Transactional
    public Booking persistPendingBooking(...) {
        bookingRepository.saveAndFlush(booking); // Chạy autocommit của SimpleJpaRepository
        outboxWriter.write(...);                 // 💥 NỔ IllegalStateException: no active tx!
        return booking;
    }
}
```

#### Code ĐÚNG trong `cinema-booking` (Tách Bean để ép đi qua Proxy):

Dự án xử lý cực kỳ bài bản ở **2 chỗ kinh điển**:
1. **`BookingService` → `BookingPersistenceService`** (`BookingService.java` dòng 176):
   `BookingService.createBooking()` (không `@Transactional`) inject bean `BookingPersistenceService` và gọi `persistenceService.persistPendingBooking(...)` (`@Transactional`). Lời gọi đi qua CGLIB Proxy của `BookingPersistenceService` → Transaction được mở chuẩn chỉnh.
2. **`BookingSagaService` → `BookingSagaTxService`** (`BookingSagaService.java` dòng 27–35):

```java
// booking-service/src/main/java/com/cinema/booking/application/BookingSagaService.java
@Service
public class BookingSagaService {
    private final BookingSagaTxService txService; // 👈 Inject Bean khác (là CGLIB Proxy!)

    public void handlePaymentSucceeded(UUID eventId, Events.PaymentSucceeded payload) {
        try {
            txService.confirmOrRequestRefund(eventId, payload); // ✅ Đi qua Proxy -> Mở TX #1
        } catch (DataIntegrityViolationException ex) {
            log.warn("Unique constraint conflict on sold_seat while confirming booking {}...", ...);
            txService.compensateSoldSeatConflict(eventId, payload); // ✅ Đi qua Proxy -> Mở TX #2 sạch sẽ!
        }
    }
}
```

> **3 cách chữa Self-Invocation (xếp từ tốt nhất → ít khuyên dùng nhất):**
> 1. **Tách sang Bean riêng** (như `BookingPersistenceService`, `BookingSagaTxService`) — thiết kế sạch, tách biệt trách nhiệm rõ ràng. *(Khuyên dùng #1)*
> 2. **Dùng `TransactionTemplate`** ngay trong cùng class (như `OutboxRelay`, `IdempotencyService`) — không phụ thuộc Proxy. *(Khuyên dùng #2)*
> 3. Self-inject (`@Lazy @Autowired Self`) hoặc `AopContext.currentProxy()` — hacky, dễ gây circular dependency, tránh dùng nếu có thể.

---

### Bẫy 2: Gắn lên `private` / `final` / `static` hoặc nhảy sang Thread khác (`@Async`, `CompletableFuture`)

Có **2 nguyên nhân gốc** khiến `@Transactional` mất tác dụng im lặng:

1. **Hạn chế của Proxy / Java bytecode:**
   - CGLIB tạo subclass `extends MyService` để `@Override` method. Java **cấm override** method `private`, `final`, hoặc `static` → Spring AOP **bỏ qua không tạo advice** (Spring Framework 6/Boot 3 đôi khi log warning, bản cũ im re!).
   - **Quy tắc thép:** `@Transactional` chỉ gắn lên method `public` (không `final`, không `static`) trên class không `final`.
2. **`ThreadLocal` không truyền sang Thread khác:**
   - Transaction nằm trong `ThreadLocal` của Thread hiện tại (`http-nio-8080-exec-1`).
   - Nếu bên trong `@Transactional` bạn bắn `CompletableFuture.runAsync(...)`, `@Async`, hoặc `parallelStream()`, thread mới (`ForkJoinPool.commonPool-worker-1`) có **`ThreadLocal` trống rỗng**!
   - Hệ quả: Query ở thread con chạy **ngoài transaction cha** (không thấy dữ liệu chưa commit của cha, và nếu cha rollback thì những gì thread con ghi **KHÔNG rollback theo**!).

#### Code SAI:

```java
@Service
public class BrokenBookingTx {
    @Transactional
    private void saveBookingAndOutbox(Booking booking) { // ❌ private: CGLIB KHÔNG override được!
        bookingRepository.save(booking);
        outboxWriter.write(...); // 💥 Không có transaction!
    }

    @Transactional
    public void cancelWithAsyncOutbox(UUID bookingId) {
        Booking b = bookingRepository.findById(bookingId).orElseThrow();
        b.cancel(Instant.now());
        bookingRepository.save(b);

        // ❌ Nhảy sang ForkJoinPool thread -> MẤT ThreadLocal transaction!
        CompletableFuture.runAsync(() -> outboxWriter.write(...));
        // 💥 Crash IllegalStateException trong background thread, còn DB booking vẫn COMMIT!
    }
}
```

#### Code ĐÚNG trong `cinema-booking`:
- Toàn bộ method `@Transactional` trong `BookingPersistenceService`, `BookingSagaTxService`, `BookingService`, `MovieService` đều là **`public`** (non-final).
- Trong `BookingSagaTxService` (`confirmOrRequestRefund`, dòng 72–159): mọi thao tác DB (`inboxGuard`, `soldSeatRepository`, `bookingRepository`, `outboxWriter`) đều chạy **tuần tự trên cùng 1 Thread** bên trong transaction; còn các tác vụ ngoài DB (Redis `seatHoldStore`, Pub/Sub `seatUpdatePublisher`, `metrics`) được đẩy vào `runAfterCommit(...)` chạy sau khi transaction đã commit xong.

---

### Bẫy 3: Rollback Rules — Checked Exception & Bẫy `try/catch` nuốt lỗi

Đây là câu hỏi **90% buổi phỏng vấn Spring Boot đều hỏi**:
> *"Mặc định `@Transactional` rollback khi gặp Exception nào? Nếu ném `IOException` thì sao?"*

**Quy tắc mặc định của Spring (`DefaultTransactionAttribute.rollbackOn`):**
- ✅ **Tự động ROLLBACK:** `RuntimeException` (Unchecked Exception) và `Error`.
- ❌ **KHÔNG ROLLBACK (vẫn COMMIT!):** Checked Exception (`Exception`, `IOException`, `SQLException`, `JsonProcessingException`, v.v.).

*Lý do lịch sử:* Spring kế thừa quy ước từ EJB — Checked Exception được xem là lỗi nghiệp vụ có thể phục hồi (application exception), còn Unchecked Exception mới là lỗi hệ thống bất thường.

**Bẫy phụ đi kèm:** Nếu bạn dùng `try { ... } catch (Exception e) { log.error(...); }` và **nuốt luôn exception** không ném ra ngoài, `TransactionInterceptor` thấy method kết thúc êm đẹp → **COMMIT luôn trạng thái dở dang!**

#### Code SAI:

```java
@Transactional // ❌ Không có rollbackFor!
public void handleWebhookBroken(String rawBody) throws JsonProcessingException {
    webhookEventRepository.recordIfAbsent(...); // Đã INSERT vào bảng webhook_event
    // Giả sử parse lỗi sau bước ghi DB -> ném Checked Exception (JsonProcessingException)
    WebhookRequest req = objectMapper.readValue(rawBody, WebhookRequest.class);
    // 💥 Kết quả: Spring KHÔNG rollback Checked Exception -> bản ghi rác vẫn bị COMMIT!
}

@Transactional
public void swallowExceptionBroken(Booking booking) {
    bookingRepository.save(booking);
    try {
        outboxWriter.write(...); // Giả sử DB lỗi constraint hoặc JSON fail
    } catch (RuntimeException e) {
        log.error("Failed to write outbox", e); // ❌ NUỐT LỖI!
        // 💥 Kết quả: Booking được COMMIT nhưng KHÔNG có Outbox Event -> mất sự kiện vĩnh viễn!
    }
}
```

#### Code ĐÚNG trong `cinema-booking` (`PaymentService.java` dòng 285–291 & `OutboxRelay.java` dòng 74–79):

1. **Wrap Checked Exception thành Unchecked Exception** (cách `cinema-booking` dùng xuyên suốt):

```java
// payment-service/src/main/java/com/cinema/payment/application/PaymentService.java
private WebhookRequest parseWebhook(String rawBody) {
    try {
        return objectMapper.readValue(rawBody, WebhookRequest.class);
    } catch (JsonProcessingException e) {
        // ✅ Chuyển Checked Exception -> Unchecked (ApiException extends RuntimeException)
        throw ApiException.badRequest("INVALID_WEBHOOK_PAYLOAD", "Malformed webhook JSON payload");
    }
}
```

```java
// common-lib/.../OutboxRelay.java (chạy trong TransactionTemplate)
} catch (Exception e) {
    // ✅ Wrap thành RuntimeException để TransactionTemplate rollback batch!
    throw new IllegalStateException("Failed to publish outbox event " + row.id(), e);
}
```

2. **Hoặc khai báo tường minh `@Transactional(rollbackFor = Exception.class)`** khi method thực sự có `throws` Checked Exception.
3. Nếu bắt buộc phải `catch` để xử lý logic nhưng vẫn muốn rollback, hãy chủ động gọi `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()` (hoặc `status.setRollbackOnly()` trong `TransactionTemplate`).

---

### Bẫy 4: `UnexpectedRollbackException` — Khi hàm con ném lỗi và hàm cha `try/catch` nuốt đi!

> **Cảnh báo:** Đây là câu hỏi phân loại ứng viên Mid/Senior cực gắt. Rất nhiều dev 2–3 năm từng gặp dòng log `Transaction silently rolled back because it has been marked as rollback-only` trên production mà không hiểu tại sao!

**Cơ chế bên dưới:**
Khi hàm Cha (`@Transactional`, `REQUIRED`) gọi hàm Con (`@Transactional`, `REQUIRED`) ở một bean khác:
1. Cả Cha và Con **dùng chung 1 Physical DB Transaction** (chung 1 JDBC Connection trong `ThreadLocal`).
2. Hàm Con ném `RuntimeException` (ví dụ `DataIntegrityViolationException` khi trùng khóa `sold_seat`).
3. `TransactionInterceptor` bọc quanh **hàm Con** bắt được exception đó. Vì Con tham gia transaction của Cha (không tự mở mới), nó không rollback ngay mà **đóng dấu cờ đỏ `rollbackOnly = true`** lên transaction dùng chung rồi ném lại exception cho Cha.
4. Hàm Cha dùng `try / catch` **bắt exception đó lại** và nghĩ: *"Ổn rồi, mình xử lý dự phòng rồi return bình thường!"*
5. Khi hàm Cha kết thúc không có exception, `TransactionInterceptor` của **hàm Cha** tiến hành gọi `commit()`.
6. `PlatformTransactionManager` kiểm tra thấy cờ **`rollbackOnly == true`** → **HỦY COMMIT, ROLLBACK TOÀN BỘ**, và ném thẳng vào mặt caller:
   `org.springframework.transaction.UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only`!

```text
  Cha (@Transactional REQUIRED) ────┐
        │                           │
        │ try {                     │  CHUNG 1 PHYSICAL TX (Conn #1)
        │   con.insertSoldSeat() ───┼──► Throw DataIntegrityViolationException
        │                           │    Interceptor của Con đánh dấu:
        │                           │    🚩 sharedTx.rollbackOnly = true !
        │ } catch (Ex e) {          │
        │   // Chạy logic bù trừ... │    (Với PostgreSQL, bản thân DB conn cũng
        │ }                         │     vào trạng thái aborted: 25P02!)
        │ return; ──────────────────┘
        ▼
  Interceptor của Cha gọi commit() ──► Thấy 🚩 rollbackOnly = true
                                   ──► ROLLBACK TẤT CẢ + Ném UnexpectedRollbackException!
```

#### Code SAI (Gắn `@Transactional` lên `BookingSagaService.handlePaymentSucceeded`):

```java
@Service
public class BrokenBookingSagaService {
    private final BookingSagaTxService txService;

    @Transactional // ❌ ĐẠI HỌA! Mở TX bao trùm cả try/catch
    public void handlePaymentSucceeded(UUID eventId, Events.PaymentSucceeded payload) {
        try {
            // Chạy chung TX với cha. Trùng UNIQUE sold_seat -> ném DataIntegrityViolationException
            // Interceptor của txService đánh dấu TX chung là rollbackOnly = true!
            txService.confirmOrRequestRefund(eventId, payload);
        } catch (DataIntegrityViolationException ex) {
            // ❌ Chạy compensation TRONG CÙNG TX đã bị đánh dấu rollbackOnly (và Postgres đã abort TX)!
            // Kết quả: Cả compensation cũng mất sạch + nổ UnexpectedRollbackException!
            txService.compensateSoldSeatConflict(eventId, payload);
        }
    }
}
```

#### Code ĐÚNG trong `cinema-booking` (`BookingSagaService.java` dòng 16–35):

Đọc lại Javadoc của chính tác giả `BookingSagaService.java`:
> *"Coordinates payment saga events **outside the transaction boundary** so a PostgreSQL unique constraint violation on `sold_seat` can roll back cleanly and trigger a fresh compensation transaction (`BookingCancelled` + `RefundRequested`)."*

```java
// booking-service/src/main/java/com/cinema/booking/application/BookingSagaService.java
@Service
public class BookingSagaService { // ✅ KHÔNG gắn @Transactional ở lớp điều phối!
    private final BookingSagaTxService txService;

    public void handlePaymentSucceeded(UUID eventId, Events.PaymentSucceeded payload) {
        try {
            // TX #1 mở & đóng trọn vẹn trong confirmOrRequestRefund.
            // Nếu trùng sold_seat -> TX #1 rollback sạch sẽ, trả Connection về pool.
            txService.confirmOrRequestRefund(eventId, payload);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Unique constraint conflict on sold_seat while confirming booking {} (payment {}): compensating with refund",
                    payload.bookingId(), payload.paymentId());
            // ✅ TX #2 hoàn toàn mới, sạch sẽ -> hủy booking + ghi Outbox RefundRequested thành công!
            txService.compensateSoldSeatConflict(eventId, payload);
        }
    }
}
```

> **Cách chữa Bẫy 4:**
> 1. **Đưa `try/catch` ra NGOÀI ranh giới transaction** (giống `BookingSagaService`) — sạch nhất và không tốn 2 connection cùng lúc.
> 2. Dùng `REQUIRES_NEW` hoặc `NESTED` (savepoint) cho hàm con **chỉ khi** thật sự cần giữ transaction cha — nhưng nhớ coi chừng Bẫy 5 ngay dưới đây!

---

### Bẫy 5: `REQUIRES_NEW` & HikariCP Connection Pool Deadlock (Sập toàn bộ hệ thống!)

**Cơ chế của `REQUIRES_NEW`:**
Khi Thread T1 đang giữ **Connection #1** (từ Transaction cha), mà gọi vào một hàm `REQUIRES_NEW`, Spring sẽ:
1. **Tạm dừng (suspend)** Transaction cha — nhưng **KHÔNG trả Connection #1 về pool**! (Vì Transaction cha chưa commit/rollback, DB vẫn đang giữ lock và state trên Connection #1).
2. Xin HikariCP cấp thêm **Connection #2** cho Transaction con.
3. Chạy xong Transaction con → commit & trả Connection #2 về pool → **resume** Transaction cha trên Connection #1.

**Kịch bản thảm họa (Connection Pool Starvation / Deadlock):**
Giả sử HikariCP cấu hình `maximumPoolSize = 20` (mặc định của HikariCP chỉ là **10**!).
Đúng giờ mở bán vé phim bom tấn, **20 HTTP request** cùng ập vào một API có cấu trúc: `Outer @Transactional` gọi `Inner REQUIRES_NEW`:

```text
  HikariCP Pool: [maximumPoolSize = 20]  (0 connection rảnh!)

  Thread 1  ── giữ Conn #1  ──► gọi REQUIRES_NEW ──► ⏳ CHỜ xin thêm 1 Conn từ Pool...
  Thread 2  ── giữ Conn #2  ──► gọi REQUIRES_NEW ──► ⏳ CHỜ xin thêm 1 Conn từ Pool...
  ...
  Thread 20 ── giữ Conn #20 ──► gọi REQUIRES_NEW ──► ⏳ CHỜ xin thêm 1 Conn từ Pool...

  🔒 DEADLOCK TOÀN HỆ THỐNG!
  - Không thread nào trả Conn của mình vì đang chờ Conn thứ 2.
  - Pool cạn 0/20 -> Mọi API khác (kể cả GET phim) cũng đứng hình!
  - Sau 30 giây (connectionTimeout), hàng loạt request chết với:
    "SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms"
```

#### Mổ xẻ `JdbcIdempotencyStore.java` & `IdempotencyService.java` trong `cinema-booking`:

Trong `JdbcIdempotencyStore.java` (dòng 48–81):
- `tryReserve(...)`, `find(...)`, `delete(...)` đều dùng `requiresNewTx` (`PROPAGATION_REQUIRES_NEW`) — để slot `idempotency_key` commit ngay lập tức, giúp request trùng lặp đến sau thấy ngay trạng thái `IN_PROGRESS` (trả `409 Conflict`).
- Riêng `complete(...)` (dòng 74–76) **KHÔNG** dùng `requiresNewTx`, để nó chạy **chung transaction** với nghiệp vụ chính!

#### Code SAI (Nếu bọc `checkout()` bằng `@Transactional` ở ngoài):

```java
// ❌ NẾU PaymentService.checkout() gắn @Transactional ở ngoài:
@Transactional // Giữ Conn #1 ngay khi vào checkout()!
public IdempotentResult<PaymentDto> checkoutBroken(...) {
    // Bên trong gọi store.tryReserve() dùng PROPAGATION_REQUIRES_NEW -> ĐÒI THÊM Conn #2!
    // Nếu 20 user cùng bấm "Thanh toán" trên pool 20 conn -> TREO CỨNG TOÀN PAYMENT SERVICE!
    return idempotencyService.execute(...);
}
```

#### Code ĐÚNG trong `cinema-booking` (`PaymentService.java` dòng 94 & `IdempotencyService.java` dòng 58–95):

`PaymentService.checkout(...)` **KHÔNG gắn `@Transactional`**. Hãy nhìn trình tự dùng connection cực kỳ kỷ luật trong `IdempotencyService.execute(...)`:

```java
// payment-service/src/main/java/com/cinema/payment/application/IdempotencyService.java
public <T> IdempotentResult<T> execute(...) {
    // Bước 1: KHÔNG có outer TX -> tryReserve() mượn 1 Conn, INSERT + COMMIT, TRẢ Conn ngay! (Max = 1 Conn)
    if (!store.tryReserve(key, userId, requestHash)) {
        return handleExisting(key, userId, requestHash, responseType);
    }

    ExecutionOutcome<T> outcome;
    try {
        // Bước 2: Mở TX nghiệp vụ (mượn 1 Conn), chạy action + store.complete() trong CÙNG 1 Conn, COMMIT, TRẢ Conn!
        outcome = transactionTemplate.execute(status -> {
            ExecutionOutcome<T> result = action.get();
            String serialized = serialize(result.body());
            store.complete(key, userId, result.statusCode(), serialized); // Không REQUIRES_NEW -> chung Conn!
            return result;
        });
    } catch (RuntimeException ex) {
        // Bước 3: TX ở Bước 2 ĐÃ rollback và TRẢ Conn về pool rồi -> delete() mượn 1 Conn sạch!
        store.delete(key, userId);
        throw ex;
    }

    // Bước 4: Gọi Payment Provider (HTTP/network) NGOÀI transaction sau khi DB đã commit!
    if (outcome.afterCommit() != null) {
        outcome.afterCommit().run();
    }
    return new IdempotentResult<>(outcome.statusCode(), outcome.body(), false);
}
```

**Đỉnh cao thiết kế:** Tại mọi thời điểm, mỗi thread chỉ giữ **tối đa 1 Connection** → **Không bao giờ xảy ra HikariCP Pool Deadlock**, dù 1.000 request ập vào cùng lúc!

> **Công thức DevOps/Performance cần nhớ khi phỏng vấn:** Nếu hệ thống bắt buộc có hàm lồng `REQUIRES_NEW` sâu `K` tầng, muốn tránh pool deadlock thì bắt buộc `HikariCP maximumPoolSize > Tomcat maxThreads * K` (hoặc giới hạn concurrency bằng semaphore/bulkhead). Nhưng giải pháp gốc rễ nhất vẫn là **không lồng `REQUIRES_NEW` bên trong một Transaction khác**!

---

### Bẫy 6: Quên `@Transactional(readOnly = true)` — Lãng phí RAM, CPU & Không tận dụng được Read Replica

Nhiều dev nghĩ `readOnly = true` chỉ để "chặn ghi cho an toàn". Thực tế, trên hệ thống Spring Data JPA + Hibernate + PostgreSQL, `readOnly = true` mang lại **4 tối ưu hóa cực mạnh**:

1. **Tắt Dirty Checking của Hibernate (Quan trọng nhất!):**
   - Với `@Transactional` mặc định (read-write): mỗi entity load lên (ví dụ danh sách 1.000 `Booking`), Hibernate phải **copy thêm 1 bản snapshot toàn bộ các field** lưu trong Persistence Context (`EntityEntry.loadedState`). Lúc sắp commit, Hibernate duyệt từng entity so sánh field hiện tại với snapshot xem có gì thay đổi để tự sinh `UPDATE` không → **tốn gấp đôi RAM & đốt CPU**.
   - Với `readOnly = true`: Spring set `Session.setDefaultReadOnly(true)` và **`FlushMode.MANUAL`** → Hibernate **không tạo snapshot, không chạy dirty checking, không auto-flush**!
2. **Tối ưu ở tầng PostgreSQL (`SET TRANSACTION READ ONLY`):**
   - JDBC Driver gửi `connection.setReadOnly(true)` → PostgreSQL đánh dấu transaction read-only, bỏ qua việc cấp phát Transaction ID (`xid`) cho các câu đọc đơn giản, giảm áp lực lên MVCC & Vacuum.
3. **Định tuyến sang Read Replica (Master/Slave Scaling):**
   - Khi scale hệ thống dùng `AbstractRoutingDataSource`, bạn kiểm tra `TransactionSynchronizationManager.isCurrentTransactionReadOnly()`:
     - `true` → chuyển query sang **Read Replica DB** (chịu tải đọc 80–90% traffic).
     - `false` → chuyển sang **Primary (Master) DB**.
4. **Hỗ trợ Lazy Loading an toàn** trong suốt hàm service (tránh `LazyInitializationException` khi đã tắt `spring.jpa.open-in-view=false`).

#### Code SAI:

```java
// ❌ Thiếu readOnly = true cho API chỉ đọc danh sách / thống kê
@Transactional
public Page<BookingDto> listBookingsBroken(BookingStatus status, Pageable pageable) {
    // Hibernate tạo snapshot cho toàn bộ entity trong Page + chạy dirty checking lúc commit
    // + Luôn bắn vào Primary DB thay vì Read Replica!
    return bookingRepository.findAll(pageable).map(mapper::toDto);
}
```

#### Code ĐÚNG trong `cinema-booking` (`BookingService.java` dòng 202–289 & `PaymentService.java` dòng 83):

```java
// booking-service/src/main/java/com/cinema/booking/application/BookingService.java
@Transactional(readOnly = true)
public List<BookingDto> getMyBookings(String userId) {
    return bookingRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
            .map(mapper::toDto)
            .toList();
}

@Transactional(readOnly = true)
public BookingDto getBooking(UUID bookingId, String userId, boolean isStaffOrAdmin) { ... }

@Transactional(readOnly = true)
public Page<BookingDto> listBookings(BookingStatus status, Pageable pageable) { ... }

@Transactional(readOnly = true)
public BookingStatsDto getStats() { ... }
```

> **Lưu ý bẫy nhỏ:** Nếu 1 hàm `readOnly = true` (Cha) gọi 1 hàm `@Transactional` (Con, mặc định `REQUIRED`, `readOnly = false`), thì transaction **vẫn là `readOnly = true`** (vì Con dùng lại transaction của Cha) → nếu Con cố chạy `INSERT/UPDATE` trên Postgres sẽ nổ lỗi `PSQLException: ERROR: cannot execute INSERT in a read-only transaction`!

---

### Bẫy 7: Giữ Transaction quá lâu khi gọi mạng (HTTP / gRPC / Redis / Email / Elasticsearch)

Đây là **nguyên nhân số 1** gây nghẽn HikariCP Pool và giữ DB row lock hàng giây trên production!

**Phép toán thực tế:**
- 1 câu `INSERT` PostgreSQL chỉ mất **~2–5 ms**.
- 1 lời gọi gRPC / HTTP Payment Gateway / Elasticsearch / SMTP gửi Email mất **100 ms – 5.000 ms** (thậm chí timeout 30 giây!).
- Nếu bạn nhét lời gọi mạng vào trong `@Transactional`:
  1. **Cạn HikariCP Pool:** 10 connection bị 10 request chậm ôm chặt suốt 5 giây → Throughput hệ thống tụt xuống còn **2 req/s** dù CPU DB chỉ 1%!
  2. **Giữ Row Lock lâu:** Các transaction khác muốn sửa cùng dòng dữ liệu bị đứng chờ → tăng nguy cơ Deadlock DB.
  3. **Bắn dữ liệu "ma" (Phantom Side-Effects):** Nếu gửi thông báo WebSocket / index Elasticsearch / gửi Kafka **bên trong** transaction rồi dòng cuối DB bị rollback, user nhìn thấy ghế đã bán (hoặc tìm thấy phim trên ES) trong khi **DB không hề có dữ liệu đó**!

#### Code SAI (Gom hết gRPC + Redis + DB + Pub/Sub vào 1 hàm `@Transactional`):

```java
@Transactional // ❌ MỞ DB CONNECTION TỪ DÒNG ĐẦU TIÊN!
public BookingDto createBookingBroken(...) {
    ShowtimeLayout showtime = showtimeClient.getShowtime(showtimeId); // ❌ Gọi gRPC 200ms khi đang ôm DB Conn!
    seatHoldStore.holdSeats(showtimeId, requestedSeats, bookingId);   // ❌ Gọi Redis khi đang ôm DB Conn!
    Booking saved = bookingRepository.saveAndFlush(booking);          // DB chỉ cần 5ms ở đây!
    seatUpdatePublisher.publishNow(...); // ❌ Bắn WebSocket TRƯỚC KHI COMMIT! Nếu commit fail -> UI sai sự thật!
    return mapper.toDto(saved);
}
```

#### Code ĐÚNG trong `cinema-booking` — Kết hợp 3 kỹ thuật vàng:

**Kỹ thuật A: Gọi mạng TRƯỚC, chỉ mở DB Transaction cho đoạn ngắn nhất (`BookingService.java` → `BookingPersistenceService.java`)**

```java
// booking-service/.../BookingService.java (KHÔNG gắn @Transactional!)
public BookingDto createBooking(...) {
    // 1. Validate + Check Redis Idempotency (KHÔNG giữ DB Connection)
    IdempotencyStore.AcquireResult acquire = idempotencyStore.tryAcquire(userId, idempotencyKey);
    ...
    try {
        // 2. Gọi gRPC sang cinema-service + kiểm tra hàng chờ ảo (KHÔNG giữ DB Connection)
        ShowtimeLayout showtime = showtimeClient.getShowtime(showtimeId);
        virtualQueueService.verifyAdmittedIfHot(showtime, queueToken);

        // 3. Giữ ghế trên Redis bằng Lua Script (KHÔNG giữ DB Connection)
        List<String> conflicts = seatHoldStore.holdSeats(showtimeId, requestedSeats, bookingId);
        seatsHeldInRedis = true;

        // 4. CHỈ MỞ DB TRANSACTION (~5ms) ở bean riêng để lưu Booking + Outbox atomically!
        Booking saved = persistenceService.persistPendingBooking(...);

        // 5. Ghi nhận Idempotency key trên Redis sau khi DB đã commit
        idempotencyStore.recordBooking(userId, idempotencyKey, saved.getId());
        return mapper.toDto(saved);
    } catch (RuntimeException ex) {
        // 6. Nếu DB lỗi -> bù trừ nhả ghế trên Redis!
        if (seatsHeldInRedis) {
            seatHoldStore.releaseSeats(showtimeId, requestedSeats, bookingId);
        }
        idempotencyStore.releaseInProgress(userId, idempotencyKey);
        throw ex;
    }
}
```

**Kỹ thuật B: Chạy Side-Effect SAU KHI COMMIT bằng `@TransactionalEventListener(AFTER_COMMIT)` (`MovieService.java` + `MovieIndexSyncListener.java`)**

```java
// movie-service/.../MovieService.java
@Transactional
public MovieDto create(MovieRequest req) {
    Movie saved = movieRepository.save(movie);
    MovieDto dto = MovieDto.from(saved);
    cacheService.evictMovieAndLists(saved.getId());
    // ✅ Chỉ đăng ký sự kiện trong bộ nhớ Spring, CHƯA gọi Elasticsearch lúc này!
    eventPublisher.publishEvent(new MovieChangedEvent(saved.getId(), MovieChangedEvent.ChangeType.UPSERT, dto));
    return dto;
}
```

```java
// movie-service/.../MovieIndexSyncListener.java
// ✅ CHỈ CHẠY KHI PostgreSQL ĐÃ COMMIT THÀNH CÔNG! Rollback thì hàm này KHÔNG chạy!
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void onMovieChanged(MovieChangedEvent event) {
    try {
        switch (event.changeType()) {
            case UPSERT -> searchAdapter.index(event.snapshot());
            case DELETE -> searchAdapter.deleteById(event.movieId());
        }
    } catch (Exception ex) {
        log.warn("Elasticsearch sync failed after commit for movieId={} action={}: {}",
                event.movieId(), event.changeType(), ex.getMessage());
    }
}
```

> **Góc soi code như Senior (Bonus từ `cinema-booking`):**
> - **Điểm cộng:** `SeatUpdatePublisher.java` (dòng 33–48) cũng dùng `TransactionSynchronizationManager.registerSynchronization(... afterCommit())` để chỉ bắn Redis Pub/Sub cập nhật sơ đồ ghế realtime **sau khi DB đã commit**.
> - **Góc cải thiện (nếu interviewer hỏi bạn review code thật):** Hãy nhìn `MovieService.search(String query)` (dòng 62–81) — nó đang gắn `@Transactional(readOnly = true)` bao quanh cả lời gọi `searchAdapter.get().search(trimmed)` (Elasticsearch HTTP call) trước khi fallback xuống PostgreSQL! Trong JPA mặc định, khi vào `@Transactional`, Hibernate có thể mượn Connection sớm (trừ khi cấu hình lazy connection proxy như `LazyConnectionDataSourceProxy`). Cách tối ưu hơn nữa là bỏ `@Transactional` ở `search()` và chỉ đặt `@Transactional(readOnly = true)` ở nhánh fallback gọi PostgreSQL! Nói được chi tiết này trong phỏng vấn là điểm cộng Senior ngay lập tức.

> **Cảnh báo nhỏ về `@TransactionalEventListener(AFTER_COMMIT)`:** Nếu bên trong listener `AFTER_COMMIT` bạn lại muốn **ghi thêm vào DB** (ví dụ lưu audit log), hãy nhớ transaction cũ **đã commit và đóng rồi**, nên bạn bắt buộc phải gắn `@Transactional(propagation = Propagation.REQUIRES_NEW)` lên listener đó (nếu dùng `REQUIRED` mặc định sẽ không tạo được transaction mới sạch sẽ để commit!).

---

## 3. Bảng đầy đủ 7 mức `Propagation` & Tình huống thực tế

`Propagation` trả lời câu hỏi: **"Khi Method B (có `@Transactional`) được gọi từ Method A, thì B sẽ dùng chung, tạo mới, hay từ chối Transaction của A?"**

| # | Propagation | Khi A **ĐANG CÓ** Transaction | Khi A **CHƯA CÓ** Transaction | Tình huống thực tế sử dụng |
|---|---|---|---|---|
| 1 | **`REQUIRED`** *(Mặc định)* | Tham gia **chung TX** của A (chung Connection & Rollback) | **Mở 1 TX mới** | 95% nghiệp vụ CRUD bình thường (`BookingPersistenceService`, `BookingSagaTxService`, `MovieService`). |
| 2 | **`REQUIRES_NEW`** | **Tạm dừng (suspend)** TX của A (vẫn giữ Conn #1!), **mở TX mới độc lập** (mượn Conn #2) | **Mở 1 TX mới** | Ghi audit log / lưu `idempotency_key` (`JdbcIdempotencyStore`) phải commit bất kể TX ngoài có rollback hay không. *(Coi chừng Bẫy 5 Pool Deadlock!)* |
| 3 | **`NESTED`** | Tạo **DB Savepoint** ngay trên **CÙNG TX & CÙNG Connection** của A! B lỗi → rollback về Savepoint, **không làm hỏng TX của A** (khác `REQUIRED` ở Bẫy 4!). A rollback → B cũng rollback theo | **Mở 1 TX mới** | Xử lý vòng lặp batch (lỗi 1 item chỉ rollback item đó mà vẫn giữ được item trước + không tốn Conn #2 như `REQUIRES_NEW`). **Lưu ý chí mạng:** `JpaTransactionManager` (Hibernate) **KHÔNG hỗ trợ `NESTED`** (ném `NestedTransactionNotSupportedException`) — chỉ dùng được với `DataSourceTransactionManager` (`JdbcTemplate`/MyBatis)! |
| 4 | **`SUPPORTS`** | Tham gia **chung TX** của A | Chạy **không cần TX** (non-transactional) | Hàm đọc dữ liệu nhẹ: nếu caller đang trong TX thì đọc nhất quán trong TX đó; nếu gọi lẻ thì khỏi tốn overhead mở TX. |
| 5 | **`MANDATORY`** | Tham gia **chung TX** của A | **Ném lỗi** `IllegalTransactionStateException` | Các hàm nội bộ bắt buộc phải nằm chung TX với caller (ví dụ cơ chế giống `OutboxWriter.write()` — ép caller phải mở TX trước, không cho chạy lẻ!). |
| 6 | **`NOT_SUPPORTED`** | **Tạm dừng (suspend)** TX của A, chạy **ngoài TX** | Chạy **không cần TX** | Gọi tác vụ không cần DB (như xuất báo cáo/gửi mail) hoặc câu lệnh không được phép chạy trong TX (như `VACUUM`, `CREATE INDEX CONCURRENTLY` trong PostgreSQL). *(Vẫn giữ Conn của A đang suspend!)* |
| 7 | **`NEVER`** | **Ném lỗi** `IllegalTransactionStateException` | Chạy **không cần TX** | Bảo vệ các hàm gọi External API chậm hoặc hàm điều phối như `BookingService.createBooking` / `BookingSagaService` — đảm bảo không ai lỡ bọc nó trong `@Transactional`! |

### So sánh nhanh 3 mức dễ nhầm nhất khi phỏng vấn: `REQUIRED` vs `REQUIRES_NEW` vs `NESTED`

```text
  REQUIRED:     [══════════ TX A + B (Chung 1 Conn, Chung số phận) ══════════]
                 B lỗi ──► Đánh dấu rollbackOnly ──► A có catch vẫn chết!

  REQUIRES_NEW: [══ TX A (Conn #1) ══ (suspend) ═══════════════ resume ══]
                                      └─ [══ TX B (Conn #2) ══] ─► B commit/rollback ĐỘC LẬP!
                                                                    A rollback KHÔNG ảnh hưởng B!

  NESTED:       [══ TX A (Conn #1) ──┬── SAVEPOINT ── TX B ──┬── tiếp tục A ══]
                                     │   B lỗi -> rollback   │
                                     │   về SAVEPOINT thôi!  │
                 A lỗi cuối hàm ─────┴───────────────────────┴──► ROLLBACK CẢ A LẪN B!
```

---

## 4. Bài tập thực chiến: Đoán kết quả — DB cuối cùng LƯU hay ROLLBACK?

> **Cách học hiệu quả:** Đọc kỹ từng đoạn code, tự lấy giấy ghi đáp án: **(1) Bảng nào ĐƯỢC LƯU, bảng nào ROLLBACK?** và **(2) Caller nhận về kết quả gì (thành công hay Exception gì)?** rồi mới mở phần đáp án!
>
> *Giả định chung cho cả 6 đề:* Dùng Spring Boot 3 + JPA/PostgreSQL, các Bean khác nhau đều được Spring inject đúng qua Proxy, `save()` ghi trực tiếp vào DB (coi như đã flush hoặc trước lúc commit).

---

### Đề 1: Self-Invocation kinh điển

```java
@Service
public class TicketService {
    @Autowired BookingRepo bookingRepo;
    @Autowired AuditRepo auditRepo;

    public void processOrder(Booking b) { // KHÔNG có @Transactional
        saveAll(b);
    }

    @Transactional
    public void saveAll(Booking b) {
        bookingRepo.save(b);
        auditRepo.save(new Audit("CREATED"));
        throw new RuntimeException("Boom!");
    }
}
```
**Câu hỏi:** Khi Controller gọi `ticketService.processOrder(b)`, trong DB có bản ghi `Booking` và `Audit` không?

<details>
<summary>👉 Xem đáp án Đề 1</summary>

- **Kết quả DB:** **CẢ `Booking` VÀ `Audit` ĐỀU ĐƯỢC LƯU (KHÔNG ROLLBACK)!**
- **Caller nhận:** `RuntimeException("Boom!")`.
- **Giải thích từng dòng:**
  1. `processOrder()` không có `@Transactional`, nên Proxy không mở transaction nào.
  2. `saveAll(b)` là lời gọi nội bộ (`this.saveAll(b)`) → **Self-Invocation (Bẫy 1)**, bỏ qua CGLIB Proxy nên `@Transactional` trên `saveAll` **hoàn toàn vô hiệu**.
  3. Bản thân `SimpleJpaRepository.save()` lại có `@Transactional` riêng (đi qua Proxy của Repository!). Do đó:
     - `bookingRepo.save(b)` tự mở TX #1 → **COMMIT ngay!**
     - `auditRepo.save(...)` tự mở TX #2 → **COMMIT ngay!**
  4. Dòng `throw new RuntimeException("Boom!")` chạy khi chẳng có TX nào đang mở → chẳng có gì để rollback!

</details>

---

### Đề 2: Checked Exception lẩn trốn

```java
@Service
public class ExportService {
    @Autowired BookingRepo bookingRepo;

    @Transactional
    public void confirmAndExport(Booking b) throws IOException {
        b.setStatus("CONFIRMED");
        bookingRepo.save(b);
        writeTicketPdfToDisk(b); // Hàm này ném java.io.IOException("Disk full")
    }
}
```
**Câu hỏi:** Khi Controller gọi `exportService.confirmAndExport(b)`, trạng thái `CONFIRMED` có được LƯU vào DB không?

<details>
<summary>👉 Xem đáp án Đề 2</summary>

- **Kết quả DB:** **`CONFIRMED` VẪN ĐƯỢC LƯU (COMMIT)!**
- **Caller nhận:** `IOException("Disk full")`.
- **Giải thích từng dòng:**
  1. `@Transactional` không khai báo `rollbackFor` → mặc định chỉ rollback khi gặp `RuntimeException` hoặc `Error` **(Bẫy 3)**.
  2. `IOException` là **Checked Exception** (kế thừa trực tiếp `Exception`, không phải `RuntimeException`).
  3. `TransactionInterceptor` thấy `IOException` không thỏa `rollbackOn()` → **vẫn gọi `commit()`** rồi mới ném `IOException` ra cho Caller!
  4. **Cách sửa:** `@Transactional(rollbackFor = Exception.class)` (và tốt hơn nữa: không ghi file/gọi I/O chậm bên trong transaction!).

</details>

---

### Đề 3: Cú lừa `UnexpectedRollbackException`

```java
@Service
public class OrderFacade {
    @Autowired OrderRepo orderRepo;
    @Autowired InventoryService inventoryService; // Bean KHÁC

    @Transactional
    public String placeOrder(Order o) {
        orderRepo.save(o);
        try {
            inventoryService.reserveSeat(o.getSeatId());
        } catch (IllegalStateException e) {
            log.warn("Seat busy, continuing as waitlist...");
        }
        return "WAITLISTED";
    }
}

@Service
public class InventoryService {
    @Autowired SeatRepo seatRepo;

    @Transactional // Mặc định Propagation.REQUIRED
    public void reserveSeat(Long seatId) {
        seatRepo.save(new SeatHold(seatId));
        throw new IllegalStateException("Seat already taken");
    }
}
```
**Câu hỏi:** Controller gọi `orderFacade.placeOrder(o)`. `Order` có lưu không? `SeatHold` có lưu không? Controller nhận về `"WAITLISTED"` hay Exception?

<details>
<summary>👉 Xem đáp án Đề 3</summary>

- **Kết quả DB:** **KHÔNG CÓ GÌ ĐƯỢC LƯU — CẢ `Order` LẪN `SeatHold` ĐỀU ROLLBACK!**
- **Caller nhận:** **`UnexpectedRollbackException`** (KHÔNG nhận được `"WAITLISTED"`!).
- **Giải thích từng dòng:**
  1. `placeOrder` mở TX #1 và lưu `Order` (chưa commit).
  2. Gọi `inventoryService.reserveSeat` (bean khác → đi qua Proxy). Vì `REQUIRED`, nó **dùng chung TX #1** với `placeOrder`.
  3. `reserveSeat` ném `IllegalStateException` (`RuntimeException`). `TransactionInterceptor` của `InventoryService` bắt lỗi, **đánh dấu TX #1 là `rollbackOnly = true`** rồi ném lại lỗi.
  4. `placeOrder` `try/catch` nuốt lỗi và `return "WAITLISTED"`.
  5. Khi thoát khỏi `placeOrder`, `TransactionInterceptor` của `OrderFacade` gọi `commit()` trên TX #1 → phát hiện cờ `rollbackOnly = true` → **ROLLBACK sạch cả `Order` lẫn `SeatHold`** và ném `UnexpectedRollbackException` **(Bẫy 4)**!

</details>

---

### Đề 4: `REQUIRES_NEW` — Ai sống, ai chết?

```java
@Service
public class PaymentOrchestrator {
    @Autowired PaymentRepo paymentRepo;
    @Autowired AuditService auditService; // Bean KHÁC

    @Transactional
    public void pay(Payment p) {
        paymentRepo.save(p);
        auditService.logAttempt(p.getId()); // REQUIRES_NEW
        throw new RuntimeException("Gateway error");
    }
}

@Service
public class AuditService {
    @Autowired AuditRepo auditRepo;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logAttempt(UUID paymentId) {
        auditRepo.save(new Audit("TRY_" + paymentId));
    }
}
```
**Câu hỏi:** Sau khi `pay(p)` ném `RuntimeException("Gateway error")`, trong DB còn `Payment` không? Còn `Audit` không?

<details>
<summary>👉 Xem đáp án Đề 4</summary>

- **Kết quả DB:**
  - `Payment`: **ROLLBACK (KHÔNG LƯU)**.
  - `Audit`: **ĐƯỢC LƯU (COMMIT THÀNH CÔNG)!**
- **Caller nhận:** `RuntimeException("Gateway error")`.
- **Giải thích từng dòng:**
  1. `pay(p)` mở TX #1 (Connection #1), lưu `Payment`.
  2. Gọi `auditService.logAttempt(...)` qua Proxy với `REQUIRES_NEW` → TX #1 bị suspend, Spring mở **TX #2 (Connection #2)** hoàn toàn độc lập.
  3. `logAttempt` kết thúc êm đẹp → **TX #2 COMMIT ngay lập tức**, bản ghi `Audit` đã yên vị trong PostgreSQL và trả Connection #2 về pool.
  4. Quay lại `pay(p)` (resume TX #1), gặp `RuntimeException` → **chỉ TX #1 bị ROLLBACK** (`Payment` mất), TX #2 đã commit từ trước nên **không thể và không bị ảnh hưởng**.
  *(Tư duy mở rộng: Nếu đổi ngược lại — `logAttempt` ném lỗi và `pay` bắt `try/catch` nuốt đi — thì TX #2 rollback nhưng TX #1 KHÔNG bị đánh dấu `rollbackOnly`, nên `Payment` vẫn COMMIT thành công!)*

</details>

---

### Đề 5: Bẫy `REQUIRES_NEW` bị... Self-Invocation!

```java
@Service
public class TrickyService {
    @Autowired PaymentRepo paymentRepo;
    @Autowired AuditRepo auditRepo;

    @Transactional
    public void pay(Payment p) {
        paymentRepo.save(p);
        this.logAttempt(p.getId()); // Gọi trong CÙNG class!
        throw new RuntimeException("Gateway error");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logAttempt(UUID paymentId) {
        auditRepo.save(new Audit("TRY_" + paymentId));
    }
}
```
**Câu hỏi:** Nhìn kỹ khác biệt với Đề 4! Trong DB còn `Payment` không? Còn `Audit` không?

<details>
<summary>👉 Xem đáp án Đề 5</summary>

- **Kết quả DB:** **CẢ `Payment` LẪN `Audit` ĐỀU ROLLBACK (KHÔNG LƯU GÌ CẢ)!**
- **Caller nhận:** `RuntimeException("Gateway error")`.
- **Giải thích từng dòng:**
  1. `pay(p)` đi qua Proxy từ bên ngoài → mở TX #1.
  2. `this.logAttempt(...)` là **Self-Invocation (Bẫy 1)** → bỏ qua Proxy → **`REQUIRES_NEW` bị phớt lờ hoàn toàn!**
  3. Vì đang chạy trên **cùng Thread**, `auditRepo.save(...)` lấy đúng Connection của TX #1 từ `ThreadLocal` để chạy!
  4. Dòng cuối `pay(p)` ném `RuntimeException` → TX #1 rollback → cuốn trôi **cả `Payment` lẫn `Audit`**!

</details>

---

### Đề 6: Nhảy sang Thread khác với `CompletableFuture` bên trong `@Transactional`

```java
@Service
public class ComboService {
    @Autowired BookingRepo bookingRepo;
    @Autowired NotificationRepo notiRepo;

    @Transactional
    public void confirmBooking(UUID id) {
        Booking b = bookingRepo.findById(id).orElseThrow();
        b.setStatus("CONFIRMED");
        bookingRepo.save(b);

        CompletableFuture.runAsync(() -> {
            notiRepo.save(new Notification(id, "CONFIRMED"));
        }).join();

        throw new RuntimeException("Post-processing failed");
    }
}
```
**Câu hỏi:** Sau khi `confirmBooking(id)` chạy xong, `Booking` có chuyển thành `CONFIRMED` không? Bảng `Notification` có bản ghi mới không?

<details>
<summary>👉 Xem đáp án Đề 6</summary>

- **Kết quả DB:**
  - `Booking`: **ROLLBACK** (vẫn giữ trạng thái cũ).
  - `Notification`: **VẪN ĐƯỢC LƯU (COMMIT)!** — Dữ liệu bị lệch (inconsistent)!
- **Caller nhận:** `RuntimeException("Post-processing failed")`.
- **Giải thích từng dòng:**
  1. `confirmBooking` mở TX #1 gắn vào `ThreadLocal` của Thread chính (`http-nio-exec-1`).
  2. `CompletableFuture.runAsync(...)` chạy trên một **Thread khác** (`ForkJoinPool`) không có TX #1 trong `ThreadLocal` **(Bẫy 2)**.
  3. `notiRepo.save(...)` thấy thread con chưa có TX nên tự mở **TX #2 riêng** (bên trong `SimpleJpaRepository.save`) rồi **COMMIT ngay**!
  4. `.join()` chờ thread con xong, sau đó thread chính ném `RuntimeException` → chỉ TX #1 rollback (`Booking` quay về trạng thái cũ), còn `Notification` đã commit ở TX #2 rồi nên nằm chết cứng trong DB!
  5. *(Còn nguy hiểm hơn: nếu bảng `notification` có Foreign Key trỏ sang `booking` vừa mới `INSERT` trong TX #1 chưa commit, thread con còn nổ lỗi Foreign Key Violation vì không nhìn thấy dữ liệu chưa commit của TX #1!)*

</details>

---

## 5. 10 Câu hỏi phỏng vấn nhanh (Quick-Fire Interview Q&A)

**Câu 1: `@Transactional` đặt ở mức Class và mức Method, cái nào thắng?**
> **Đáp:** Mức **Method ghi đè mức Class**. Pattern chuẩn rất hay dùng: gắn `@Transactional(readOnly = true)` ở đầu Class Service (mặc định tối ưu cho mọi hàm đọc), rồi chỉ gắn `@Transactional` (readOnly = false) lên các hàm ghi (`create`, `update`, `delete`).

**Câu 2: Tại sao Hibernate + `JdbcTemplate` (như `BookingRepository` + `OutboxWriter`) có thể chạy chung 1 DB transaction trong Spring Boot?**
> **Đáp:** Vì `JpaTransactionManager` không chỉ quản lý JPA `EntityManager`, mà còn tự động bind JDBC `Connection` của nó vào `TransactionSynchronizationManager` (qua `ThreadLocal` theo key `DataSource`). Khi `JdbcTemplate` hỏi `DataSourceUtils.getConnection(dataSource)`, nó nhận đúng Connection đang mở transaction đó.

**Câu 3: Khi nào bạn dùng `TransactionTemplate` thay cho `@Transactional`?**
> **Đáp:** Khi cần: (1) Khoanh vùng transaction **hẹp tới từng block code** để tránh ôm lời gọi HTTP/gRPC/Redis vào trong DB transaction (như `IdempotencyService`), (2) Tránh tạo thêm Bean phụ chỉ để né Self-Invocation (như `OutboxRelay`), hoặc (3) Cần `try/catch` xử lý rollback/compensation tường minh hoặc thiết lập `REQUIRES_NEW` gọn gàng (như `JdbcIdempotencyStore`).

**Câu 4: Điều gì xảy ra nếu hàm `private` được gắn `@Transactional`?**
> **Đáp:** Không mở transaction (hoặc không có hiệu lực với Spring AOP Proxy mặc định) vì CGLIB hoạt động bằng cách tạo subclass kế thừa và override method, mà Java không cho phép override method `private` (tương tự với `final` và `static`). *(Lưu ý nhỏ: chỉ có AspectJ compile-time/load-time weaving mới hỗ trợ, nhưng 99% dự án Spring Boot dùng Spring AOP Proxy).*

**Câu 5: Tại sao `BookingService.createBooking` gọi gRPC và giữ ghế Redis TRƯỚC khi vào `@Transactional`?**
> **Đáp:** Để giảm thời gian giữ HikariCP DB Connection từ vài trăm ms xuống chỉ ~5ms (chỉ giữ cho đoạn `INSERT booking` + `INSERT outbox_event`), tránh cạn Connection Pool khi traffic cao và tránh giữ row lock lâu. Nếu bước DB thất bại, khối `catch` sẽ thực hiện bù trừ (compensation) nhả ghế Redis.

**Câu 6: Sự khác nhau giữa `save()` và `saveAndFlush()` trong một `@Transactional` method?**
> **Đáp:** `save()` mới đưa entity vào Hibernate Persistence Context (có thể chưa bắn `INSERT/UPDATE` xuống DB cho đến lúc commit hoặc trước một query mới). `saveAndFlush()` ép Hibernate bắn SQL xuống DB **ngay lập tức** (vẫn chưa commit!). Dự án `cinema-booking` dùng `soldSeatRepository.flush()` trong `BookingSagaTxService` (dòng 124) có chủ đích: để lỗi `DataIntegrityViolationException` (trùng ghế) nổ ra **ngay trước khi** sinh mã vé và ghi `BookingConfirmed` vào Outbox!

**Câu 7: Khi nào dùng `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` thay vì `@EventListener` thường?**
> **Đáp:** Khi listener thực hiện **side-effect ra ngoài DB** (đồng bộ Elasticsearch như `MovieIndexSyncListener`, bắn Redis Pub/Sub/WebSocket, gửi Email, bắn Kafka). `@EventListener` thường chạy **đồng bộ ngay bên trong transaction** — nếu sau đó DB rollback thì side-effect đã lỡ bắn ra ngoài mất rồi! `AFTER_COMMIT` đảm bảo chỉ chạy khi PostgreSQL đã commit chắc chắn.

**Câu 8: Làm sao biết trong 1 hàm có đang nằm trong transaction thật sự hay không?**
> **Đáp:** Kiểm tra `TransactionSynchronizationManager.isActualTransactionActive()` (chính xác như `OutboxWriter.java` dòng 34 làm!). Đừng nhầm với `isSynchronizationActive()` — vì khi dùng `Propagation.SUPPORTS` không có outer TX, synchronization có thể bật nhưng `isActualTransactionActive()` vẫn là `false`.

**Câu 9: Tại sao `REQUIRES_NEW` có thể làm sập app dưới tải cao, và cách phòng tránh?**
> **Đáp:** Vì nó **giữ nguyên Connection #1** của transaction cha ở trạng thái suspend và đòi thêm **Connection #2** từ HikariCP. Nếu số request đồng thời chạm `maximumPoolSize`, mọi thread đều cầm 1 connection và chờ nhau lấy connection thứ 2 → **Pool Deadlock** cho tới khi hết `connectionTimeout`. Cách tránh: thiết kế để gọi tác vụ `REQUIRES_NEW` **ngoài** transaction cha (như cách `IdempotencyService` gọi `store.tryReserve()` trước khi mở `transactionTemplate`).

**Câu 10: Bật `spring.jpa.open-in-view=true` (mặc định của Spring Boot!) liên quan gì đến `@Transactional` và hiệu năng?**
> **Đáp:** Open Session in View (OSIV) giữ Hibernate Session (và đôi khi là JDBC Connection nếu có query/lazy-load ở tầng Controller/Jackson serialize JSON) mở suốt vòng đời HTTP Request, **vượt ra ngoài ranh giới `@Transactional`**! Hậu quả giống Bẫy 7: làm chậm trả Connection về HikariCP Pool và dễ gây lỗi N+1 bí mật lúc serialize DTO. Best practice production luôn là: **`spring.jpa.open-in-view=false`** + fetch đủ dữ liệu (JOIN FETCH / `@EntityGraph`, như `findWithSeatsById` trong `BookingService`) ngay trong `@Transactional(readOnly = true)`.

---

## TÓM TẮT 1 PHÚT TRƯỚC KHI VÀO PHÒNG PHỎNG VẤN

1. **Cơ chế:** CGLIB Proxy → `TransactionInterceptor` → `PlatformTransactionManager` → bind JDBC Connection vào `ThreadLocal` qua `TransactionSynchronizationManager`.
2. **Né 7 bẫy:** Không tự gọi `this.txMethod()` · Chỉ gắn lên `public` non-final & không nhảy thread · Nhớ Checked Exception không rollback mặc định · Không `try/catch` nuốt lỗi của hàm con `REQUIRED` · Không lồng `REQUIRES_NEW` trong outer TX kẻo Deadlock HikariCP · Luôn gắn `readOnly = true` cho hàm đọc · Giữ transaction ngắn nhất có thể, đẩy network call ra trước TX hoặc sau commit (`AFTER_COMMIT`).
