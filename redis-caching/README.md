# Redis Caching cho Java Backend

Bạn mở chi tiết phim 42, đóng màn hình rồi mở lại. Vì sao hai lần đều trả cùng JSON nhưng lần hai có thể không chạy SQL? Sau khi học hãy thử trả lời thêm câu khó hơn. Nếu quản trị viên đổi tiêu đề giữa hai lần đó, lúc nào người xem vẫn thấy tên cũ?

## Mở phòng thực hành

Dùng PowerShell tại thư mục gốc, Docker Desktop đang chạy. Tạo một Redis riêng trong container, không cần mở cổng và không đụng vào cache của ứng dụng.

```powershell
docker run -d --name cinema-redis-lab redis:7-alpine
docker exec -it cinema-redis-lab redis-cli
```

Khi thấy dấu nhắc 127.0.0.1:6379>, chỉ nhập các dòng ở khối redis trong từng bài. Cửa sổ thứ hai cũng dùng lệnh docker exec ở trên. Thoát bằng QUIT. Lần sau nếu container đã dừng thì dùng docker start cinema-redis-lab trước khi exec. Chỉ dùng các key lab: trong bài. Dữ liệu mẫu coi phim 42 là “Mua he”, giá 80000, version 1.

## Học theo thứ tự

| Buổi | Đọc và làm | Tự kiểm tra |
|---|---|---|
| 1 | [Bộ nhớ, lệnh và kiểu dữ liệu](01-du-lieu.md) | Biết dữ liệu nào cần SET, HSET, ZADD |
| 2 | [Cache-aside, TTL và chi phí](02-cache-aside.md) | Tự tạo miss, hit và hết hạn |
| 3 | [Spring Cache trong movie-service](03-spring.md) | Đọc được key và dự đoán SQL |
| 4 | [Dữ liệu cũ và sự cố đồng loạt](04-race.md) | Vẽ thời điểm ghi sai |
| 5 | [Atomicity, Lua và khóa](05-atomic.md) | Thử hai phiên cùng lấy khóa |
| 6 | [Bộ nhớ, độ bền và cluster](06-van-hanh.md) | Điều tra Redis chậm và đầy |
| 7 | [Thi thử và bài tích hợp](07-thi.md) | Giải thích thiết kế trong 5 phút |

Mỗi bài có phần đọc trước khi mở terminal. Khi làm lab, ghi dự đoán trước mỗi lệnh. Khi so sánh tốc độ, đo cùng dữ liệu, cùng tải ở trạng thái cache trống và sau khi đã nạp. Số trong ví dụ tính toán là giả định.
