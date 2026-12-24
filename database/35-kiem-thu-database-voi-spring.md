# 35. Kiểm thử database với Spring

**Unit test Mockito chứng minh được gì?**

Mock kiểm tra nhánh xử lý và lời gọi repository. Để kiểm chứng FK, unique, native SQL, migration và khóa, chạy PostgreSQL cùng major version bằng Testcontainers. Dùng @DataJpaTest với cấu hình tránh thay bằng DB nhúng. flush để đẩy SQL và clear để buộc đọc lại từ DB.

## Điều gì khiến một test tạo cảm giác an toàn giả?

Một test lưu đơn, gọi findById rồi so sánh có thể chỉ kiểm tra object đang nằm trong bộ nhớ. Hãy chọn điều muốn chứng minh trước khi chọn loại test. Nếu cần chứng minh cột price được ghi chính xác, phải đọc lại giá trị qua đường đi có chạm DB.

### Ba mức kiểm chứng

```java
// Ví dụ bên trong test đã mở transaction
entityManager.persist(booking);
entityManager.flush();
entityManager.clear();
Booking actual = entityManager.find(Booking.class, booking.getId());
```

Sau persist, bạn có một entity đang được quản lý. Sau flush, SQL đã được đẩy tới DB. Sau clear, lần find phải lấy lại trạng thái ngoài cache cấp một. Nếu cần kiểm tra điều một request khác nhìn thấy, hãy commit và mở transaction mới. Khi kiểm tra mapping, có thể dùng thêm JdbcTemplate đọc cột trực tiếp để tránh cùng một lỗi chuyển đổi ở cả đầu ghi và đầu đọc.

### Đọc sai kết quả test song song

Một lỗi phổ biến là để transaction A insert rồi chờ B hoàn tất trước khi commit A. B đang chờ chính A giải phóng ràng buộc nên test hết giờ. Vẽ trình tự dự kiến trước khi code.

| Bước | Worker A | Worker B | Test điều phối |
|---|---|---|---|
| 1 | Sẵn sàng | Sẵn sàng | Mở cổng bắt đầu |
| 2 | Tự chạy và commit nếu được | Tự chạy và commit nếu được | Chờ có giới hạn |
| 3 | Báo kết quả | Báo kết quả | Dùng phiên mới để kiểm tra |

Mỗi worker phải có ranh giới transaction riêng. Dữ liệu chuẩn bị cần commit để cả hai nhìn thấy. Sau test, dọn các dòng đã commit bằng mã suất dành riêng cho lần chạy. Rollback của luồng điều phối không bao trùm những transaction riêng đó.

## Thực hành

```sql
SELECT user_id,count(*) FROM booking GROUP BY user_id HAVING count(*)>1;
```

Thiết kế test hai người mua A1 như thế nào?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Dùng hai connection và transaction riêng, đồng bộ thời điểm bắt đầu bằng latch, đặt timeout, để transaction thắng commit trước khi đợi cả hai hoàn tất. Kiểm tra đúng một dòng đã bán từ connection thứ ba, trạng thái đơn thua và không còn ghế bán dở. Test rollback mặc định có thể che lỗi chỉ xuất hiện lúc commit.

</details>

[Mục lục](README.md) · [Bài tiếp theo](mock.md)
