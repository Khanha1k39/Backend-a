# 4. Cache trả nhanh nhưng trả sai

## Tái hiện việc ghi lại dữ liệu cũ

Mở hai redis-cli trên cùng container lab. Dùng key db để đóng vai bản ghi gốc trong bài mô phỏng. Đây là hai lệnh riêng biệt để bạn chủ động dừng ở giữa và quan sát.

| Bước | Phiên A đọc | Phiên B sửa |
|---|---|---|
| 1 | SET lab:db v1 | |
| 2 | DEL lab:copy | |
| 3 | GET lab:db rồi nhớ v1 | |
| 4 | | SET lab:db v2 |
| 5 | | DEL lab:copy |
| 6 | SET lab:copy v1 EX 60 | |
| 7 | MGET lab:db lab:copy | |

Kết quả v2, v1. Dù B đã sửa nguồn trước khi xóa cache, A vẫn ghi lại giá trị đọc từ trước. Xóa cache trước commit còn có thêm cửa sổ để reader lấy bản chưa đổi. Một cách giảm lỗi là giữ mốc version độc lập và so sánh nguyên tử trước khi cho phép nạp vào cache. Nếu chỉ đọc phiên bản trong key đã bị xóa thì không còn mốc để so. Với endpoint buộc phải đọc dữ liệu mới, cân nhắc đọc thẳng nguồn chính.

## Phân biệt bằng phân bố key

| Hiện tượng | Mẫu log | Cơ chế | Cách thử giảm |
|---|---|---|---|
| Penetration | Nhiều lượt hỏi id không có | Miss lặp lại vì không có giá trị để lưu | Cache kết quả thiếu có hạn, xác thực id |
| Stampede trên key nóng | 1000 miss cùng phim sau một lần hết hạn | Nhiều request cùng chạy loader | Gộp lượt tải cùng key, chờ có giới hạn |
| Avalanche | Nhiều phim cùng hết hạn một lúc | Tải dồn từ nhiều key | Jitter, nạp trước có giới hạn |
| Hot key | Một key có hit cao nhưng một node quá tải | Mọi request đều tới cùng node | Cache ngắn cục bộ nếu chấp nhận cũ, giảm kích thước payload |

Jitter rải mốc hết hạn **giữa nhiều key**. Nếu chỉ có một key, tại thời điểm nó hết hạn, mọi reader vẫn có thể cùng miss. Single-flight gom tác vụ đang chạy theo key. Request đầu tạo Future, các request khác cùng chờ Future đó. Khi loader thất bại, phải hoàn tất Future với lỗi và dọn nó để lần tới có thể thử lại.

## Kiến thức nâng cao về Bloom filter

Một mảng bit ban đầu toàn 0. Khi thêm ID, nhiều hàm băm đánh dấu các vị trí. Khi hỏi, chỉ cần một vị trí bằng 0 là chắc chắn chưa được thêm theo giả định bộ lọc đầy đủ. Nếu mọi vị trí đều 1, có thể chúng được đánh dấu bởi các ID khác. Đó là false positive, ứng dụng vẫn cần đọc DB. Nếu ứng dụng quên cập nhật khi vừa tạo phim, bộ lọc thiếu dữ liệu có thể khiến phim mới bị từ chối. Redis 7 Alpine trong lab không mặc định cung cấp lệnh của RedisBloom.

**Phỏng vấn.** Tại sao giảm TTL từ 10 phút xuống 1 giây vẫn có thể sai? Một request chốt tiền diễn ra 50 ms sau khi đổi giá vẫn có thể đọc bản cũ. Hơn nữa TTL ngắn làm tăng tần suất nạp. Xác định yêu cầu độ mới của từng thao tác trước khi điều chỉnh.

[Tiếp theo · Lua và khóa](05-atomic.md)
