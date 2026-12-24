# 2. Tự đóng vai ứng dụng để hiểu cache

## Bốn khái niệm dễ lẫn

Hit là tìm thấy dữ liệu dùng được. Miss là không có dữ liệu cho key cần lấy. TTL là thời gian sống còn lại. Invalidation là làm bản sao mất hiệu lực theo sự kiện, ví dụ khi chỉnh sửa phim. Dữ liệu có thể cũ trong khi TTL vẫn còn.

Cache-aside đặt quyết định ở phía ứng dụng. Thử mô phỏng request đầu tiên bằng cách chạy từng dòng. Giả sử SELECT từ DB trả phim Mua he.

```redis
DEL lab:movie:42
GET lab:movie:42
SET lab:movie:42 "Mua he" EX 15
GET lab:movie:42
TTL lab:movie:42
```

GET đầu trả nil. Khoảng giữa GET và SET chính là nơi Java gọi DB. GET sau trả Mua he. Đợi hơn 15 giây rồi chạy lại GET và TTL. Bạn thấy nil và -2. Nếu SET lại mà bỏ EX, TTL thành -1 nghĩa là key tồn tại nhưng không tự hết hạn. SET ghi đè thông thường làm mất TTL cũ trừ khi yêu cầu giữ bằng KEEPTTL. Gắn hạn ngay trong SET giúp tránh tình huống tiến trình dừng sau SET trước EXPIRE.

## Đọc đúng luồng bằng Java

```java
// Mã minh họa. Cache lưu cả kết quả không tìm thấy.
MovieEntry read(long id) {
    String key = "movie:" + id;
    MovieEntry cached = cache.get(key);
    if (cached != null) {
        return cached;
    }
    MovieEntry loaded = repository.findById(id)
        .map(MovieEntry::found)
        .orElseGet(MovieEntry::missing);
    Duration ttl = loaded.found() ? Duration.ofMinutes(10) : Duration.ofSeconds(30);
    cache.put(key, loaded, ttl);
    return loaded;
}
```

Cache miss và “DB xác nhận không có phim” mang hai nghĩa khác nhau. Nếu lưu null cho cả hai thì lần đọc kế tiếp không phân biệt được. Nếu DB timeout, hãy xử lý như lỗi hạ tầng. Gắn kết quả missing vào lúc đó có thể khiến phim tồn tại bị trả 404 suốt 30 giây.

## So sánh chiến lược bằng câu hỏi ai thực hiện ghi

| Mô hình | Điều xảy ra | Đánh đổi |
|---|---|---|
| Read-through | Lớp cache gọi loader khi thiếu | Caller đơn giản, loader phải hiểu nguồn dữ liệu |
| Write-through | Đường ghi đồng bộ cập nhật nơi lưu bền qua lớp cache | Tăng chi phí ghi, phải định nghĩa hành vi khi một bên lỗi |
| Write-behind | Nhận ghi trước, đẩy xuống nơi lưu bền sau | Gộp được nhiều lần ghi nhưng cần bảo vệ hàng đợi khi crash |
| Cache-aside | Ứng dụng tự đọc bù và vô hiệu hóa | Chủ động chính sách nhưng phải xử lý ghi đồng thời |

Với giá vé, màn hình tham khảo có thể dùng giá cache. Bước chốt tiền phải kiểm tra giá có hiệu lực theo chính sách bán. Nếu hai bước định nghĩa giá khác nhau, cần lưu báo giá có thời hạn hoặc thông báo thay đổi trước khi thu tiền.

## Tính bằng số

Giả sử 1000 lượt đọc mỗi giây, hit 90%, hit mất 2 ms và miss mất tổng 42 ms. DB nhận khoảng 100 lượt đọc mỗi giây. Độ trễ trung bình là 6 ms. Khi Redis mất hoàn toàn, DB có thể phải nhận 1000 lượt mỗi giây. Nếu DB chỉ chịu 300, cần giới hạn lượng gọi xuống, ưu tiên endpoint quan trọng và có thể trả lỗi tạm thời. Tốc độ trung bình đẹp không cho biết hệ thống chịu được lúc cache lạnh.

**Tự làm.** Với hit 75% và 2000 request/giây, đoán số lượt đọc DB. Đáp án là 500 nếu mỗi miss truy vấn đúng một lần, chưa có gom request hay retry.

[Tiếp theo · Spring Cache](03-spring.md)
