# 5. Pipeline, transaction, Lua và quyền sở hữu khóa

## Giảm lượt mạng và giữ tính nguyên tử

Pipeline gửi nhiều lệnh trước khi chờ từng phản hồi. Nếu 50 lượt khứ hồi tốn 2 ms mỗi lượt, gom lệnh tiết kiệm phần lớn 100 ms chờ mạng trong ví dụ tuần tự. Client vẫn cần nhận đủ phản hồi. Pipeline không cung cấp điều kiện “chỉ ghi B nếu A trống” một cách nguyên tử.

MULTI đưa lệnh vào hàng đợi đến EXEC. Khi EXEC chạy, lệnh của client khác không chen giữa các lệnh đã xếp. Hãy thử lỗi sai kiểu dữ liệu.

```redis
SET lab:n text
MULTI
INCR lab:n
SET lab:after yes
EXEC
GET lab:after
```

INCR lỗi khi thực thi nhưng GET cuối vẫn trả yes. Với lỗi cú pháp khiến lệnh không xếp hàng được, EXEC có thể hủy cả nhóm. Phân biệt hai thời điểm lỗi này với rollback trong PostgreSQL.

## Bài hai cửa sổ về WATCH

A chạy SET lab:version 1 rồi WATCH lab:version và GET lab:version. B chạy SET lab:version 2. A lần lượt chạy MULTI, SET lab:version 3, EXEC. Kết quả EXEC rỗng do khóa đã đổi. Đọc lại được 2. Nếu cần thử lại, bắt đầu từ WATCH và đọc lại dữ liệu trước khi quyết định giá trị mới.

## Khóa có thời hạn

```redis
SET lab:lock tokenA NX PX 5000
SET lab:lock tokenB NX PX 5000
```

Nếu chạy trong 5 giây và key đang trống, lần đầu OK, lần sau nil. Đợi 6 giây rồi chạy lại câu thứ hai. B trở thành chủ. A lúc này thức dậy sau một đợt GC dài. Nếu A chỉ DEL, nó sẽ xóa nhầm khóa của B. Thay bằng kiểm tra và xóa trong cùng một lần EVAL ngay sau khi B lấy khóa.

```redis
EVAL "if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end" 1 lab:lock tokenA
GET lab:lock
```

Số 1 sau script là số lượng key. KEYS[1] là lab:lock. ARGV[1] là tokenA. Kết quả 0 và tokenB nếu khóa B còn hạn. Trong ứng dụng, sinh token riêng cho mỗi lần lấy khóa. Script thực thi nguyên tử với các client khác nhưng nếu lỗi giữa chừng thì lệnh đã ghi trước lỗi có thể còn hiệu lực. Kiểm tra điều kiện trước khi bắt đầu ghi và tránh script dài.

## Fencing token giải quyết lỗi khác

A giữ quyền số 7 rồi tạm dừng, B được cấp số 8 và ghi thành công. Nếu nơi lưu đích cũng giữ số quyền lớn nhất đã chấp nhận thì nó có thể từ chối lệnh muộn mang số 7. Token ngẫu nhiên dùng để mở khóa đúng chủ không thể tự cho biết ai mới hơn. Cơ chế fencing cần nguồn số tăng đáng tin cậy và nơi nhận thực sự kiểm tra. Với bán vé, giữ thêm ràng buộc duy nhất theo suất và ghế tại DB.

[Tiếp theo · Vận hành](06-van-hanh.md)
