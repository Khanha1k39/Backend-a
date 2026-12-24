# 27. Flyway và triển khai không gián đoạn

**Đổi tên cột khi hai phiên bản app cùng chạy thế nào?**

Flyway theo dõi version và checksum trong flyway_schema_history. Giữ migration versioned đã áp dụng, thêm bản tiếp theo. ddl-auto=validate kiểm tra mapping khi khởi động. Thử cả DB rỗng và DB có dữ liệu cũ. DDL có thể chờ hoặc giữ khóa mạnh.

## Schema cũng có phiên bản

Giả sử phiên bản ứng dụng cũ đọc cột user_id còn phiên bản mới đọc customer_id. Rolling deployment có một khoảng thời gian cả hai bản phục vụ request. DDL có thể hoàn toàn đúng cú pháp nhưng vẫn làm một nửa request lỗi.

### Một lần khởi động của Flyway

Flyway tìm migration, đối chiếu lịch sử, kiểm tra tính hợp lệ và áp dụng bản còn thiếu theo cấu hình. V2 chạy trước V10 theo thứ tự version. R__ thường dùng cho định nghĩa có thể áp dụng lại như view khi checksum đổi. Khi môi trường staging đã chạy V2, việc sửa V2 trên máy cá nhân làm hai lịch sử khác nhau. Tạo V3 để cả hai có đường tiến chung.

### Thêm ràng buộc cho dữ liệu đã có

Muốn buộc total_amount không âm ở bảng lớn, có thể chia thao tác như sau trên bản sao thử nghiệm.

```sql
ALTER TABLE booking ADD CONSTRAINT amount_nonnegative
    CHECK (total_amount >= 0) NOT VALID;
ALTER TABLE booking VALIDATE CONSTRAINT amount_nonnegative;
```

Bước đầu tránh quét kiểm tra toàn bộ dòng cũ ngay lúc thêm, vẫn kiểm soát dòng mới hoặc cập nhật. Giữa hai bước, tìm các dòng âm và xác định chúng là lỗi hay khoản hoàn tiền hợp lệ. Bước sau xác minh dữ liệu còn lại. Nếu Flyway bọc cả hai trong cùng transaction, khóa bước đầu có thể tồn tại đến cuối. Muốn giảm thời gian giữ khóa, chia thành các lần triển khai có ranh giới commit rõ ràng.

Khi rollback ứng dụng, hãy thử chạy phiên bản cũ trên schema vừa mở rộng. Nếu vẫn đọc ghi được, có thể phục hồi service trước khi xử lý phần migration tiếp theo.

## Thực hành

```sql
SELECT column_name,data_type,is_nullable FROM information_schema.columns WHERE table_name='booking' AND table_schema=pg_my_temp_schema()::regnamespace::text;
```

Đổi user_id thành customer_id theo trình tự nào?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Thêm cột nullable, triển khai ghi cả hai, đợi phiên bản cũ ngừng ghi, backfill theo lô, đối chiếu và chuyển đọc, sau thời gian rollback mới bỏ cột cũ. CREATE INDEX CONCURRENTLY cần chạy ngoài transaction block, kiểm tra index invalid nếu thất bại.

</details>

[Mục lục](README.md) · [Bài tiếp theo](28-outbox-inbox-va-idempotency.md)
