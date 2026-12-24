# 21. Chống bán trùng ghế

**Hai người cùng thấy A1 còn trống, ai thắng?**

SELECT kiểm tra trước không đủ vì cả hai có thể cùng thấy trống. Redis giữ ghế tạm để phản hồi sớm. Khi chốt bán, UNIQUE(showtime_id,seat_code) ở sold_seat buộc tối đa một bản ghi cho mỗi ghế của suất. Ghi nhiều ghế của cùng đơn trong một transaction để tránh bán một phần.

## Phân biệt ghế đang chọn, đang giữ và đã bán

Trên trình duyệt, một ô màu xanh chỉ nói rằng lần đọc gần nhất thấy ghế trống. Sau đó khách chọn ghế, hệ thống có thể cấp quyền giữ tạm trong vài phút. Khi kết quả thanh toán đến, cần xác định lại ai còn quyền mua trước khi phát vé.

### Đi theo một tình huống hết hạn

| Thời điểm | Khách An | Khách Bình |
|---|---|---|
| 09:00 | Giữ A1, tạo đơn chờ | |
| 09:05 | Quyền giữ hết hạn | |
| 09:06 | | Giữ A1 và chốt thành công |
| 09:07 | Kết quả thu tiền đến muộn | |

Đơn An và Bình có booking_id khác nhau nên cùng có A1 trong lịch sử chọn ghế là hợp lý. Tại 09:07, chỉ kiểm tra tiền đã thu sẽ bỏ qua việc Bình đã có vé. Phải xét trạng thái đơn và kết quả ghi vào tập ghế đã bán.

### Phác thảo một giao dịch chốt vé

1. Nhận diện sự kiện thanh toán để xử lý lặp an toàn. Đọc đơn và kiểm tra trạng thái, số tiền, mã giao dịch.
2. Giành quyền chuyển trạng thái bằng version hoặc khóa dòng. Ghi toàn bộ ghế theo thứ tự thống nhất.
3. Ghi sự kiện xác nhận cùng transaction. Chỉ công bố kết quả thành công sau commit.
4. Nếu có lỗi unique, rollback cả nhóm. Trong giao dịch riêng, phân biệt sự kiện gửi lại cho cùng đơn với hai đơn khác nhau để quyết định xử lý bù.

Đây là phương án thiết kế để phân tích. Thử thay A1 bằng bộ A1,A2 trong đó chỉ A2 bị tranh. Nếu A1 vẫn được bán cho đơn thua, hệ thống đã vi phạm yêu cầu mua đủ bộ.

## Thực hành

```sql
CREATE TEMP TABLE sale_demo(showtime_id bigint,seat_code text,booking_id int, UNIQUE(showtime_id,seat_code));
INSERT INTO sale_demo VALUES(10,'A1',1);
INSERT INTO sale_demo VALUES(10,'A1',4) ON CONFLICT DO NOTHING RETURNING *;
```

Nếu thanh toán đã thành công nhưng insert thua thì sao?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Lệnh hai trả 0 dòng. Không xác nhận đơn thua. Cần đối soát, yêu cầu hoàn tiền có khóa chống lặp và theo dõi đến khi hoàn tất. Nếu dùng DO NOTHING cho nhiều ghế, kiểm tra đủ số dòng trước commit. Xem lab hai phiên để quan sát chờ khóa.

</details>

## Lab hai phiên

Trong DB học riêng, A chạy câu đầu bên dưới ở auto-commit. Mở thêm B trên cùng DB.

```sql
CREATE TABLE cinema_sale(showtime_id int,seat_code text,booking_id int,PRIMARY KEY(showtime_id,seat_code));
-- A
BEGIN;
INSERT INTO cinema_sale VALUES(10,'A1',1);
-- B
BEGIN;
INSERT INTO cinema_sale VALUES(10,'A1',4);
```

B chờ kết quả A. COMMIT ở A. B nhận lỗi 23505, chạy ROLLBACK ở B. Kiểm tra bằng SELECT * FROM cinema_sale ở cả hai. Thử lại đổi A1 thành A2 và lần này ROLLBACK ở A, B có thể ghi và COMMIT. Sau khi kết thúc cả hai transaction, chạy `DROP TABLE cinema_sale;` để dọn bảng lab.

[Mục lục](README.md) · [Bài tiếp theo](22-spring-transactional-va-propagation.md)
