# 34. SQL injection và phân quyền

**Một người có thể đọc đơn của người khác qua id không?**

PreparedStatement bind giá trị riêng với cú pháp. Với tên cột sort, ánh xạ enum sang danh sách cột cho phép. Tham số hóa không kiểm tra quyền sở hữu. Lấy danh tính từ principal đã xác thực, đưa điều kiện người dùng vào truy vấn. Tách tài khoản migration có DDL và runtime chỉ có quyền cần dùng.

## Hợp đồng dữ liệu của một endpoint

Giả sử endpoint lịch sử nhận userId, khoảng ngày và cột sắp xếp. ID người gọi xác định quyền xem, khoảng ngày xác định phạm vi dữ liệu, tên cột quyết định cấu trúc câu SQL. Mỗi phần có cách kiểm tra riêng.

### Mẫu truy vấn có giới hạn quyền

```java
String order = switch (sort) {
    case NEWEST -> "created_at DESC, id DESC";
    case PRICE -> "total_amount DESC, id DESC";
};
String sql = "SELECT id, status FROM booking "
           + "WHERE user_id = ? ORDER BY " + order + " LIMIT ?";
try (PreparedStatement ps = connection.prepareStatement(sql)) {
    ps.setString(1, authenticatedUserId);
    ps.setInt(2, pageSize);
    // Đọc và chuyển kết quả thành DTO tại đây.
}
```

Hai thứ tự trong ví dụ đều do lập trình viên định nghĩa. Placeholder thứ nhất chỉ nhận giá trị. Placeholder thứ hai nhận số lượng dòng, vẫn cần giới hạn pageSize hợp lý để tránh một request tải quá nhiều dữ liệu.

### Kiểm tra theo từng tầng

Ở controller, lấy danh tính từ principal. Ở service, phân biệt người xem đơn cá nhân và nhân viên được giao quyền đối soát. Ở repository, lọc ngay theo phạm vi người dùng khi lấy đơn. Ở DB, GRANT SELECT trên bảng cho phép đọc dữ liệu theo quyền bảng, muốn hạn chế theo từng dòng có thể dùng thêm Row Level Security.

Với pool dùng chung, thông tin áp dụng ở phạm vi session có thể ảnh hưởng người mượn tiếp theo. Nếu dùng ngữ cảnh tenant trong DB, đặt nó trong phạm vi transaction và thử hai người liên tiếp dùng cùng connection.

## Thực hành

```sql
PREPARE mine(int,text) AS SELECT id FROM booking WHERE id=$1 AND user_id=$2;
EXECUTE mine(1,'binh');
DEALLOCATE mine;
```

Vì sao kết quả rỗng dù đơn 1 tồn tại?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Đơn 1 thuộc an. Nếu client tự gửi user_id thì vẫn có thể khai sai danh tính. Viết integration test với hai principal. Khi điều tra SQL chậm, che email, token và tham số nhạy cảm trong log.

</details>

[Mục lục](README.md) · [Bài tiếp theo](35-kiem-thu-database-voi-spring.md)
