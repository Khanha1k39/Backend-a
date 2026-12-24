# 22. Spring Transactional và propagation

**Vì sao ném exception vẫn commit?**

Trong chế độ proxy, gọi this.method() nội bộ bỏ qua interceptor của phương thức được gọi. RuntimeException và Error thoát ra mặc định gây rollback. Checked exception cần rollbackFor khi muốn hủy. Bắt lỗi rồi trả bình thường có thể commit nếu transaction chưa bị đánh dấu rollback-only.

## Theo chân một lời gọi qua Spring proxy

Khi Spring quản lý một service có transaction, bean mà controller nhận thường là một proxy. Proxy có cơ hội chạy logic trước và sau khi gọi đối tượng thật. Đây là lý do vị trí gọi phương thức có ảnh hưởng đến việc mở transaction.
```text
Controller
  -> proxy của BookingService
       -> transaction manager mở hoặc tham gia transaction
       -> BookingService thực thi nghiệp vụ
       -> flush và commit hoặc rollback
  <- controller nhận kết quả hoặc exception
```

### Đọc ví dụ như khi debug

```java
@Service
class CheckoutService {
    @Transactional
    public void checkout() {
        saveBooking();
        writeAudit();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeAudit() {
        // ghi lịch sử
    }
}
```

Đây là đoạn minh họa lược bỏ hàm saveBooking. Controller gọi checkout qua proxy nên có transaction. Đến writeAudit, Java gọi trực tiếp trên đối tượng hiện tại. Annotation thứ hai không tạo giao dịch riêng trong chế độ proxy thông thường. Nếu checkout ném RuntimeException sau khi ghi audit, cả hai phần có thể cùng mất.

Tách AuditService thành bean khác rồi gọi qua proxy của nó để áp dụng REQUIRES_NEW. Lúc đó nếu audit tham chiếu FK tới đơn chưa commit của giao dịch ngoài, giao dịch trong có thể không thấy đơn hoặc phải chờ. Hãy chọn điểm ghi dựa trên nội dung cần lưu. Audit “đã thử đặt” khác với sự kiện “đã đặt thành công”.

### Ba thuộc tính dễ nhầm

Propagation trả lời có tham gia giao dịch đang có hay không. Isolation quy định mức quan sát khi giao dịch thực sự được mở. readOnly là gợi ý tối ưu cho hạ tầng, một số cấu hình còn hạn chế ghi. Khi một hàm REQUIRED tham gia giao dịch sẵn có, đừng kỳ vọng nó tự đổi isolation giữa chừng.

## Thực hành

```sql
SELECT id,status FROM booking WHERE id=2;
```

Outer REQUIRED gọi bean khác REQUIRED bị lỗi runtime rồi outer bắt lại, kết quả gì?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Nếu interceptor bên trong đã đánh dấu rollback-only trên giao dịch chung, outer có thể gặp UnexpectedRollbackException khi commit. REQUIRES_NEW mở giao dịch độc lập, có thể cần thêm connection. NESTED dùng savepoint khi transaction manager hỗ trợ. Theo dõi ranh giới ở [BookingPersistenceService](../booking-service/src/main/java/com/cinema/booking/application/BookingPersistenceService.java).

</details>

[Mục lục](README.md) · [Bài tiếp theo](23-jpa-persistence-context-va-flush.md)
