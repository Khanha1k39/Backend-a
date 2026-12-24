# 1. Redis giữ gì trong bộ nhớ?

## Một request đọc phim

PostgreSQL giữ bản ghi lâu dài của phim. Khi Java cần chi tiết, nó có thể truy vấn bảng, ánh xạ kết quả thành DTO rồi chuyển thành JSON. Nếu 1000 người mở cùng một phim, phần việc tạo cùng một kết quả có thể lặp 1000 lần. Ta giữ bản JSON đã tính ở Redis và gắn cho nó tên lab:movie:42. Tên đó gọi là key, phần dữ liệu gọi là value.

Redis chạy trong tiến trình riêng. Java gửi lệnh qua kết nối, Redis đọc cấu trúc trong RAM rồi trả dữ liệu. HashMap cục bộ trong hai JVM chứa hai bản riêng. Hai JVM nối cùng Redis có thể đọc chung một giá trị, đổi lại có chi phí mạng, mã hóa và khả năng mất kết nối. PostgreSQL cũng tận dụng RAM. Lợi ích trong ví dụ đến từ việc tra theo khóa và dùng lại kết quả đã dựng.

## Chọn kiểu theo thao tác cần làm

| Kiểu | Hình dung | Phép toán thực tế |
|---|---|---|
| String | Một chuỗi byte, có thể chứa JSON hoặc số | GET cả DTO, INCR lượt xem |
| Hash | Nhiều field trong một key | Đổi riêng giá mà vẫn giữ tên |
| List | Dãy có thứ tự, chấp nhận trùng | Đưa công việc vào cuối, lấy ở đầu |
| Set | Tập phần tử phân biệt | Kiểm tra user đã thích phim chưa |
| Sorted Set | Mỗi thành viên có một điểm | Xếp hạng phim theo lượt xem |
| Stream | Chuỗi bản ghi có ID, có thể đọc lại | Nhóm worker nhận và xác nhận công việc |

Hãy đọc từng cặp lệnh và tự nói key, field, value nằm ở đâu.

```redis
SET lab:views 10
INCR lab:views
HSET lab:m42 title "Mua he" price 80000
HGET lab:m42 price
RPUSH lab:queue first second
LPOP lab:queue
SADD lab:fans an an binh
SCARD lab:fans
ZADD lab:top 12 m42 15 m43
ZREVRANGE lab:top 0 1 WITHSCORES
```

Trên phiên dữ liệu mới, bộ đếm thành 11, giá là 80000, hàng đợi trả first. Tập fan chỉ có 2 người. Phim m43 xếp trước m42. Chạy lại cả khối, số phần tử **mới thêm** do SADD trả về là 0. Một thay đổi trên server có thể có kết quả khác khi retry.

## Vì sao một lệnh chậm ảnh hưởng khách khác?

Trên một Redis node, phần thực thi các lệnh dữ liệu thông thường chủ yếu diễn ra tuần tự. I/O và một số việc nền có thể chạy luồng khác. Một lệnh xử lý quá nhiều phần tử chiếm thời gian của luồng thực thi, khiến GET nhỏ phải đợi. Một lệnh có độ phức tạp trung bình O(1) theo số khóa vẫn cần thời gian chép giá trị lớn ra mạng.

```redis
TYPE lab:m42
GET lab:m42
SCAN 0 MATCH lab:* COUNT 10
```

TYPE trả hash. GET trên hash báo WRONGTYPE vì nó đòi String. SCAN trả cursor và danh sách key, lặp lại với cursor trả về cho tới 0. COUNT là gợi ý, một lượt có thể rỗng trước khi kết thúc. Khi dữ liệu thay đổi có thể gặp khóa lặp, vì vậy tác vụ duyệt cần chịu được xử lý trùng.

**Phỏng vấn.** Vì sao không lưu tất cả phim trong một key JSON? Mỗi lần đọc một phim phải truyền cả danh sách hoặc cần cơ chế xử lý bổ sung. Hai người sửa hai phim dễ ghi đè cả khối. Tách theo ID cho phép xóa, hết hạn và đo dung lượng từng phim độc lập.

[Tiếp theo · Cache-aside](02-cache-aside.md)
