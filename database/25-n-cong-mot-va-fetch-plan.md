# 25. N cộng một và fetch plan

**Tại sao 20 đơn sinh 21 query?**

Một query lấy đơn rồi mỗi lần mapper duyệt collection chưa tải lại phát một query. LAZY trì hoãn truy cập, EAGER yêu cầu tải sớm nhưng vẫn có thể dùng nhiều SELECT. Khi context đóng, truy cập proxy chưa tải có thể gây LazyInitializationException. Đếm SQL với nhiều đơn khác nhau để xác nhận.

## Nhìn N+1 qua log

API lịch sử cần hiển thị người mua, tổng tiền và mã từng ghế. Truy vấn đầu tải danh sách đơn. Sau đó mapper gọi getSeats().size() trên từng đơn. Với collection LAZY chưa được tải và không có batch, log minh họa có dạng sau.
```text
SELECT ... FROM booking WHERE user_id = ?       -- an
SELECT ... FROM booking_seat WHERE booking_id = ?  -- 1
SELECT ... FROM booking_seat WHERE booking_id = ?  -- 2
```

N là số collection cần khởi tạo thêm. Với 20 đơn, mỗi lượt mạng mất 4 ms thì riêng 21 lượt tuần tự có thể mất khoảng 84 ms chưa tính xử lý. Index nhanh cho mỗi câu vẫn để lại chi phí đi về qua mạng.

### Chọn dữ liệu theo màn hình

Ở [repository của dự án](../booking-service/src/main/java/com/cinema/booking/infrastructure/persistence/BookingRepository.java), tìm findWithSeatsById. EntityGraph nêu rằng seats cần được tải trong lần lấy này. Hibernate quyết định cách thực thi nên hãy xác nhận bằng log. Với trang chỉ hiển thị tổng tiền, có thể lấy DTO gồm id và totalAmount để tránh dựng collection.

### Nhận biết khi sửa quá tay

Một đơn có 3 ghế và 4 lần thanh toán. Nếu cùng fetch hai tập con bằng join, DB có thể trả 12 dòng cho một đơn. Hibernate còn có thể từ chối fetch đồng thời nhiều collection dạng bag. Với hai tập lớn, thử dùng hai truy vấn theo nhóm rồi ghép theo ID.

Khi đo lại, tách câu count cho Page khỏi các câu lấy ghế. Thử dữ liệu 1, 10 và 50 đơn trong context mới. Số SELECT tăng theo từng đơn là dấu hiệu cần điều tra.

## Thực hành

```sql
WITH page AS (SELECT id FROM booking ORDER BY created_at DESC,id DESC LIMIT 2) SELECT p.id,s.seat_code FROM page p LEFT JOIN booking_seat s ON s.booking_id=p.id ORDER BY p.id DESC;
```

Vì sao không LIMIT trực tiếp sau JOIN FETCH collection?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Giới hạn dòng join có thể cắt mất ghế hoặc khiến Hibernate phân trang trong RAM. Lấy trang ID trước rồi fetch theo IN và phục hồi thứ tự. DTO projection hợp màn hình ít cột, batch fetch giảm lượt query. [BookingRepository](../booking-service/src/main/java/com/cinema/booking/infrastructure/persistence/BookingRepository.java) dùng EntityGraph cho seats. Kiểm tra SQL thực tế.

</details>

[Mục lục](README.md) · [Bài tiếp theo](26-jdbc-hikaricp-va-batching.md)
