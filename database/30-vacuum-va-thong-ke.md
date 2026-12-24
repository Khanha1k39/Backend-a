# 30. VACUUM và thống kê

**Vì sao DELETE nhiều mà file vẫn lớn?**

MVCC giữ phiên bản cũ cho snapshot còn cần. VACUUM thu hồi chỗ để tái sử dụng, thường giữ phần lớn file. ANALYZE cập nhật thống kê cho planner. Autovacuum thực hiện bảo trì và chống wraparound. Transaction lâu có thể giữ mốc khiến phiên bản cũ chưa dọn được.

## Điều gì còn lại sau khi UPDATE?

Lúc 9 giờ, transaction A đọc đơn có giá 80000 bằng snapshot ổn định. Lúc 9 giờ 1, B sửa giá thành 90000 và commit. Một truy vấn mới thấy 90000, còn A vẫn có thể cần phiên bản 80000. Xóa phiên bản cũ ngay tại thời điểm B commit sẽ phá khả năng đọc của A.

### Khi cả hai phiên đã kết thúc

Sau khi không còn snapshot cần bản cũ, không gian của nó có thể được dọn. Visibility map giúp nhận biết trang có toàn bộ dòng nhìn thấy được đối với các giao dịch liên quan, hỗ trợ Index Only Scan bỏ qua bước kiểm tra heap. Free space map giúp tìm trang còn chỗ cho lần ghi tiếp theo.

### Cập nhật có thể tránh thêm index entry khi nào?

Trong trường hợp thông thường, HOT update có thể xảy ra khi phiên bản mới vừa cùng trang và thay đổi không chạm các cột mà index thông thường phụ thuộc. Nếu thêm index vào updated_at rồi luôn sửa cột này, cơ hội HOT có thể giảm. Đọc n_tup_upd và n_tup_hot_upd trong pg_stat_user_tables trước và sau cùng một loại tải để kiểm tra.

### Vì sao thống kê thay đổi plan?

Nếu bảng có một triệu dòng và 99% đã hoàn tất, giá trị PENDING hiếm hơn nhiều so với ước lượng chia đều hai trạng thái. ANALYZE thu thập mẫu, tần suất giá trị phổ biến và biểu đồ phân bố. Khi hai cột phụ thuộc nhau, thống kê riêng từng cột vẫn có thể ước lượng sai, lúc đó xem xét extended statistics cho nhóm cột.

## Thực hành

```sql
SELECT relname,n_live_tup,n_dead_tup,last_autovacuum,last_analyze FROM pg_stat_user_tables ORDER BY n_dead_tup DESC LIMIT 5;
```

Có nên chạy VACUUM FULL ngay khi thấy nhiều dead tuples?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Đây là số ước lượng. Kiểm tra xu hướng, phiên lâu và hoạt động autovacuum. VACUUM FULL viết lại bảng, cần thêm dung lượng và khóa ACCESS EXCLUSIVE. Bảng tạm do phiên tự ANALYZE khi cần, autovacuum không truy cập được.

</details>

[Mục lục](README.md) · [Bài tiếp theo](31-partition-va-vong-doi-du-lieu.md)
