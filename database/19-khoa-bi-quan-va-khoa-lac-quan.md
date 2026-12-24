# 19. Khóa bi quan và khóa lạc quan

**Khi nào chọn @Version?**

Optimistic locking đọc version rồi ghi với điều kiện version cũ, phù hợp khi ít xung đột. Hibernate kiểm tra số dòng khi flush. Pessimistic locking dùng SELECT FOR UPDATE trong transaction để chặn ghi cạnh tranh đến khi kết thúc. SELECT thường vẫn đọc phiên bản đã commit. Khóa dòng không khóa được ghế chưa tồn tại.

## Chọn thời điểm phát hiện xung đột

Khóa lạc quan đặt câu hỏi ở cuối thao tác “Dữ liệu mình đã đọc còn hiện hành không?”. Khóa bi quan đặt câu hỏi ngay từ đầu “Mình có thể giữ quyền sửa dòng này đến cuối giao dịch không?”.

### Một lần bấm thanh toán và một lần hết hạn

Hai worker lấy đơn 2 ở version 0. Worker thanh toán xác nhận thành công và tăng version thành 1. Job hết hạn vẫn giữ object version 0. Hibernate tạo điều kiện so sánh version khi flush. Nếu không có dòng khớp, nó báo xung đột. Bắt lỗi ở bên ngoài transaction rồi đọc lại. Khi thấy đã xác nhận, job kết thúc.

Nếu hai worker đều dùng SELECT FOR UPDATE trước khi kiểm tra, worker thứ hai đợi. Tại READ COMMITTED, sau khi lấy được khóa nó cần xét trạng thái vừa nhận. Tổn phí chờ tăng theo thời gian giữ khóa.

### Ba cách phản ứng khi tài nguyên bận

- FOR UPDATE thông thường chờ đến khi có thể lấy khóa hoặc bị hủy.
- NOWAIT báo lỗi ngay, phù hợp thao tác có thể yêu cầu thử lại.
- SKIP LOCKED bỏ qua dòng đang bận. Worker xử lý hàng chờ có thể làm việc khác. Màn hình hiển thị tất cả ghế có thể thiếu dữ liệu nếu dùng cách này.

Biến version Java chỉ hữu ích khi mọi đường ghi cạnh tranh đều tham gia giao thức. Nếu một batch cập nhật bằng SQL trực tiếp nhưng quên tăng version, entity đã đọc từ trước vẫn có thể qua được điều kiện version cũ.

## Thực hành

```sql
BEGIN;
UPDATE booking SET status='CONFIRMED',version=version+1 WHERE id=2 AND version=0 AND status='PENDING' RETURNING version;
UPDATE booking SET status='EXPIRED',version=version+1 WHERE id=2 AND version=0 RETURNING id;
ROLLBACK;
```

Worker hết hạn nhận 0 dòng có được ghi đè không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Đọc lại trong giao dịch mới và kiểm tra trạng thái. Lần đầu trả 1, lần hai rỗng. Xem [Booking](../booking-service/src/main/java/com/cinema/booking/domain/Booking.java) và [job hết hạn](../booking-service/src/main/java/com/cinema/booking/application/BookingExpiryService.java). Native SQL phải tự xử lý version.

</details>

[Mục lục](README.md) · [Bài tiếp theo](20-deadlock-va-cho-khoa.md)
