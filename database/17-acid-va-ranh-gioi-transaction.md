# 17. ACID và ranh giới transaction

**Nếu lưu đơn xong mà lưu ghế lỗi thì sao?**

Atomicity gộp thay đổi để cùng thành công hoặc hủy. Consistency đòi hỏi giữ quy tắc dữ liệu qua constraint và logic ứng dụng. Isolation quy định giao dịch thấy tác động của nhau thế nào. Durability bảo vệ commit theo cấu hình ghi log. PostgreSQL mặc định chạy từng lệnh trong transaction riêng nếu không mở khối.

## Từ lúc bấm đặt đến lúc nhận xác nhận

Một transaction là nhóm thao tác mà chương trình chọn làm một đơn vị hoàn tất. Với chuyển tiền từ ví An sang ví rạp, sau mỗi câu lệnh riêng lẻ tổng tiền có thể tạm lệch. Ta muốn người khác chỉ quan sát trạng thái hợp lệ trước hoặc sau lần chuyển.

### Tách bốn lời hứa

| Thuộc tính | Ví dụ nếu thiếu |
|---|---|
| Atomicity | Ví An đã trừ, ví rạp chưa cộng sau lỗi |
| Consistency | Cả hai câu lệnh đều chạy nhưng trừ 80000 và cộng 8000 |
| Isolation | Hai người cùng chi số dư cuối vì cùng quyết định trên dữ liệu cũ |
| Durability | Đã nhận xác nhận commit bền vững nhưng mất giao dịch sau khởi động lại |

DB không tự biết hai con số phải bằng nhau nếu ta chưa mã hóa quy tắc đó. Trường hợp thứ hai vẫn có thể xảy ra trong một transaction hoàn toàn nguyên tử.

### Khi lỗi xảy ra giữa chừng

Gõ BEGIN rồi chạy một lệnh vi phạm unique trong PostgreSQL. Các lệnh sau thường bị từ chối với 25P02 cho đến khi rollback hoặc quay lại savepoint hợp lệ đã tạo trước lỗi. Lỗi đầu tiên mới giải thích nguyên nhân. Trong Spring, hãy tìm exception gốc trong log.

Nếu mạng đứt ngay khi client đợi COMMIT, server có thể đã commit nhưng client mất phản hồi. Trước khi tạo đơn mới, tra lại theo mã yêu cầu duy nhất. Đây là điểm khác giữa biết giao dịch thất bại và chưa biết kết quả.

## Thực hành

```sql
BEGIN;
UPDATE booking SET status='EXPIRED' WHERE id=2;
SAVEPOINT step1;
DELETE FROM booking_seat WHERE booking_id=2;
ROLLBACK TO step1;
SELECT status,seat_code FROM booking JOIN booking_seat ON booking_id=id WHERE id=2;
ROLLBACK;
```

Trước và sau ROLLBACK cuối thấy gì?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Trong giao dịch thấy EXPIRED và B1. Cuối cùng trở về PENDING và B1. Savepoint chỉ hoàn tác phần sau mốc. Một email đã gửi ra ngoài vẫn tồn tại dù DB rollback, nên cần thiết kế riêng cho tác động bên ngoài.

</details>

[Mục lục](README.md) · [Bài tiếp theo](18-mvcc-va-isolation.md)
