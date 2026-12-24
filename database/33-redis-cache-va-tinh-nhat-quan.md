# 33. Redis cache và tính nhất quán

**Nếu đã có Redis thì cần DB làm gì?**

Cache-aside đọc cache, miss thì đọc DB và lưu có TTL. Sau khi ghi DB thành công, xóa cache. Có race khi reader đã đọc bản cũ nhưng ghi lại cache sau khi writer xóa. TTL giới hạn thời gian tồn tại của bản cũ nếu không tiếp tục gia hạn. Dùng version khi cần tránh ghi đè bằng dữ liệu cũ.

## Đọc giá trị nào khi có hai bản sao?

Trong mô hình cache-aside, bản ghi DB là nguồn dữ liệu gốc. Redis lưu câu trả lời có thể tính lại. Một key cần mô tả đủ điều kiện tạo ra câu trả lời. Ví dụ danh sách phim theo thành phố, ngày và ngôn ngữ cần đủ ba giá trị trong khóa. Nếu bỏ thành phố, người ở Hà Nội có thể nhận lịch TP.HCM.

### Dựng lại race bằng hai request

1. Reader không thấy cache, đọc đơn 2 ở version 0 và bị tạm dừng.
2. Writer commit đơn version 1 rồi xóa cache.
3. Reader tiếp tục, lưu version 0 vào key vừa bị xóa.
4. Reader tiếp theo thấy phiên bản cũ dù thao tác invalidation đã chạy đúng thứ tự trong writer.

Muốn chặn lần ghi cũ, cần một mốc version còn tồn tại ngay cả khi xóa nội dung. Nếu chỉ so với giá trị trong key đã mất thì không còn gì để so. Có thể giữ mốc riêng và kiểm tra nguyên tử tại Redis hoặc chọn đọc DB cho bước đòi hỏi thông tin mới.

### Có đáng cache hay không?

Giả sử hit mất 2 ms, miss mất 42 ms gồm cả tải DB. Với tỷ lệ hit 90%, trung bình là 0.9 × 2 + 0.1 × 42 = 6 ms. Nhưng 10% request vẫn phải chờ miss, do đó p95 có thể gần 42 ms. Đo cả latency khi Redis mất kết nối và tốc độ DB chịu được khi phải nhận toàn bộ tải.

## Thực hành

```sql
SELECT id,status,version FROM booking WHERE id=2;
```

1000 request cùng miss một key thì xử lý sao?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Gộp yêu cầu tải cùng khóa, phân tán TTL bằng jitter và giới hạn tải về DB. Với giữ nhiều ghế, Lua kiểm tra toàn bộ rồi mới ghi trong cùng lần chạy trên Redis. TTL có thể hết trước thanh toán. Vẫn cần kiểm tra trạng thái và unique khi chốt ở DB.

</details>

[Mục lục](README.md) · [Bài tiếp theo](34-sql-injection-va-phan-quyen.md)
