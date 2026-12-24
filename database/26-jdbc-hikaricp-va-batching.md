# 26. JDBC HikariCP và batching

**Vì sao CPU DB thấp mà request vẫn timeout?**

Connection pool cho mượn kết nối hữu hạn. Nếu 10 connection đều chờ HTTP trong transaction, request thứ 11 phải chờ dù DB rảnh. 5 replica mỗi replica 20 connection có thể dùng 100 kết nối, cần cộng các service khác. Đo active, pending, thời gian giữ và thời gian lấy connection.

## Một request dùng kết nối trong bao lâu?

JDBC là API để gửi lệnh từ Java đến DB. Driver hiểu giao thức PostgreSQL. HikariCP quản lý một nhóm connection vật lý để nhiều request lần lượt mượn. Khi trả connection được bọc bởi pool, lần close thường đưa nó về pool. Đoạn sau mô tả JDBC thuần bên ngoài transaction do Spring quản lý.
```java
String sql = "select status from booking where id = ?";
try (Connection c = dataSource.getConnection();
     PreparedStatement ps = c.prepareStatement(sql)) {
    ps.setObject(1, bookingId);
    try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
            return rs.getString("status");
        }
    }
}
```

ResultSet bắt đầu trước dòng đầu tiên. next di chuyển con trỏ và trả false khi hết. Với UUID trong dự án, bind UUID trực tiếp giúp driver xác định kiểu. Trong ứng dụng dùng transaction Spring, dùng JdbcTemplate hoặc repository để lấy đúng connection tham gia transaction.

### Tính nhu cầu trung bình

Nếu mỗi giây có 100 lượt mượn và mỗi lượt giữ 40 ms thì trung bình khoảng 4 kết nối đang dùng ở trạng thái ổn định. Một cuộc gọi mạng kéo thời gian giữ lên 400 ms khiến con số thành 40. Đây là ước lượng trung bình, cần kiểm tra thêm đỉnh tải và độ trễ đuôi trước khi chọn maximumPoolSize.

### Timeout xảy ra ở đâu?

connectionTimeout giới hạn thời gian xin kết nối. statement_timeout tác động khi DB xử lý một lệnh. Khi app báo lỗi ở bước lấy connection, truy vấn của request đó có thể chưa đến PostgreSQL. Kiểm tra thread dump và các request đang giữ connection lâu nhất.

## Thực hành

```sql
SELECT state,count(*) FROM pg_stat_activity WHERE datname=current_database() GROUP BY state;
```

Nhập 100000 ghế bằng saveAll có chắc gửi một câu SQL?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

saveAll có thể lặp từng entity. Đo số batch, bật hibernate.jdbc.batch_size phù hợp, flush và clear theo lô để giới hạn bộ nhớ. IDENTITY có thể cản insert batching. Tách commit theo lô chỉ khi có cách tiếp tục sau lỗi. So sánh với JDBC batch hoặc COPY nếu nhập thô.

</details>

[Mục lục](README.md) · [Bài tiếp theo](27-flyway-va-trien-khai-khong-gian-doan.md)
