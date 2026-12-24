# 20. Deadlock và chờ khóa

**Hai request cùng treo có chắc là deadlock?**

A chờ B là chờ khóa. Nếu B cũng cần tài nguyên A giữ thì có chu trình. PostgreSQL phát hiện và hủy một giao dịch với 40P01. Giảm xác suất bằng cách sắp ghế theo một thứ tự chung trước khi ghi, giữ transaction ngắn và tránh chờ mạng trong lúc giữ khóa.

## Vẽ đồ thị chờ trước khi sửa

Mỗi transaction là một đỉnh. Vẽ mũi tên từ người cần tài nguyên sang người đang giữ nó. A → B → C có thể tự giải quyết khi C hoàn thành. A → B → A không có ai tự đi tiếp được. Một vòng có thể gồm nhiều hơn hai phiên.

### Lỗi do thứ tự lấy ghế

An chọn A1 rồi A2. Bình chọn A2 rồi A1. Nếu mỗi người đã khóa được ghế đầu, cả hai đều cần ghế còn lại. Cho mọi request sắp theo (showtime_id, seat_code) trước khi lấy khóa sẽ loại kiểu đảo thứ tự này. Nếu còn khóa ở bảng thanh toán hoặc trigger khác, phải xét cả thứ tự truy cập các bảng đó.

### Đọc dấu hiệu trên hệ thống

Khi gặp chờ lâu, quan sát phiên chặn đầu chuỗi. State idle in transaction nghĩa là ứng dụng đã mở giao dịch và đang chưa gửi câu SQL tiếp. Nó có thể đang gọi dịch vụ thanh toán trong lúc giữ khóa. Cột query lúc đó có thể chỉ là câu gần nhất. Lần theo request tương ứng trong log ứng dụng để tìm khoảng thời gian bị bỏ trống.

Trong Java, tránh để luồng chính giữ transaction rồi chờ Future của luồng phụ đang cần khóa đó. PostgreSQL chỉ thấy phần chờ trong DB nên có thể không phát hiện chu trình đi qua mã Java. Đặt timeout và thu hẹp ranh giới giao dịch giúp phát hiện vấn đề sớm.

## Thực hành

```sql
SELECT pid,state,wait_event_type,wait_event,pg_blocking_pids(pid) AS blockers FROM pg_stat_activity WHERE datname=current_database();
```

Sau khi một transaction bị hủy, thử lại câu SQL cuối được không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Rollback trước, chạy lại toàn bộ nghiệp vụ trong transaction mới nếu an toàn, có giới hạn và khoảng nghỉ ngẫu nhiên. Kiểm tra tác động bên ngoài đã xảy ra chưa. lock_timeout giới hạn chờ khóa, statement_timeout giới hạn cả thời gian câu lệnh.

</details>

## Lab hai phiên

Mở hai cửa sổ psql vào cùng DB lab riêng. Bảng tạm ở bài trước chỉ hiện trong một phiên. Chạy ở A với auto-commit, rồi dùng cả A và B. Nếu chạy lại hãy chọn tên mới cho bảng.

```sql
CREATE TABLE cinema_deadlock(id int PRIMARY KEY, state text);
INSERT INTO cinema_deadlock VALUES(1,'free'),(2,'free');
```

Ở cả hai cửa sổ chạy BEGIN. A chạy `SELECT * FROM cinema_deadlock WHERE id=1 FOR UPDATE;`. B làm tương tự với id=2. A tiếp tục khóa id=2, lúc này A chờ. B khóa id=1. Đợi một bên báo lỗi deadlock. ROLLBACK cả hai rồi chạy lại với thứ tự 1 trước 2 cho cả hai bên. Khi B chờ ở 1, cho A lấy 2 rồi commit để B đi tiếp. Kết thúc hai transaction rồi xóa bảng bằng `DROP TABLE cinema_deadlock;`.

[Mục lục](README.md) · [Bài tiếp theo](21-chong-ban-trung-ghe.md)
