# 23. JPA persistence context và flush

**Sửa entity không gọi save có ghi không?**

Entity mới là transient. Khi được quản lý trong persistence context, Hibernate theo dõi thay đổi và tạo UPDATE khi flush. Sau clear hoặc đóng context nó thành detached. merge chép dữ liệu vào bản managed và trả về bản đó. remove đánh dấu xóa. Cache cấp một gắn với context và định danh entity.

## Ba lớp cần phân biệt khi đọc code JPA

JPA là đặc tả quy định cách Java ánh xạ đối tượng và quản lý entity. Hibernate là một triển khai. Spring Data JPA tạo repository và cung cấp các thao tác thường dùng trên EntityManager. Khi thấy repository.save, cần biết entity đang ở trạng thái nào và transaction còn mở không.

### Lần theo một entity

```java
Booking first = em.find(Booking.class, id);
Booking second = em.find(Booking.class, id);
boolean same = first == second;
em.detach(first);
Booking managed = em.merge(first);
```

Giả sử id tồn tại và cùng một persistence context. Hai biến đầu cùng trỏ tới một object nên same bằng true. Khi detach first, second cũng trỏ tới object đã tách. Sau merge hãy tiếp tục làm việc với managed. Nếu sửa trên first sau merge, những thay đổi đó không tự truyền sang bản managed.

### Dirty checking phát hiện gì?

Hình dung lúc đọc, Hibernate ghi nhận trạng thái PENDING. Bạn thay đổi thông qua phương thức nghiệp vụ thành CONFIRMED. Khi flush, Hibernate có thể so trạng thái hiện tại với bản ban đầu hoặc dùng cơ chế theo dõi thay đổi trên entity đã tăng cường bytecode. Nếu phát hiện cần ghi, nó tạo UPDATE và kiểm tra version nếu có.

Chạy em.clear() ngay sau khi sửa nhưng trước khi flush có thể làm mất thay đổi chưa đồng bộ. Ngược lại, sau một UPDATE native, find cùng id có thể trả object cũ vì nó vẫn nằm trong context. Khi điều tra, hãy bật log SQL và kiểm tra xem lần đọc thứ hai có thực sự gửi SELECT.

### Bẫy khi bắt exception

Nếu lỗi unique xuất hiện lúc commit ngoài thân phương thức service thì try/catch quanh save có thể chưa thấy nó. Muốn buộc kiểm tra sớm một constraint kiểm tra ngay, có thể flush trong transaction. Khi flush thất bại, kết thúc transaction lỗi trước khi thử xử lý tiếp.

## Thực hành

```sql
BEGIN;
UPDATE booking SET total_amount=81000 WHERE id=2;
SELECT total_amount FROM booking WHERE id=2;
ROLLBACK;
```

Nếu flush thành công rồi rollback có mất tiền sửa không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Trong phiên thấy 81000, sau rollback còn 80000. flush đồng bộ SQL, commit kết thúc thành công giao dịch. AUTO có thể flush trước truy vấn liên quan. Bulk JPQL bỏ qua trạng thái entity đang giữ nên flush thay đổi cần lưu rồi clear hoặc refresh trước khi đọc lại.

</details>

[Mục lục](README.md) · [Bài tiếp theo](24-mapping-quan-he-va-cascade.md)
