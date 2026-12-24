# 29. WAL checkpoint và phục hồi

**Mất điện ngay sau commit thì sao?**

PostgreSQL ghi log thay đổi trước khi ghi trang dữ liệu tương ứng xuống đĩa. Với cấu hình bền vững thông thường, commit đợi WAL được flush cục bộ. Checkpoint tạo mốc để giảm lượng WAL cần phát lại sau sự cố. Bảng tạm lab không dùng để đánh giá độ bền sau crash.

## Tại sao commit không phải ghi lại cả bảng?

Hãy hình dung một giao dịch sửa dòng trong ba trang dữ liệu khác nhau. Ghi ngẫu nhiên từng trang ra đĩa ngay lúc commit sẽ tốn nhiều lượt I/O. PostgreSQL có thể sửa trang trong shared buffers, đánh dấu trang bẩn và ghi thông tin thay đổi vào dòng WAL tuần tự.

### Ba mốc dễ nhầm

1. **Insert WAL** tạo bản ghi log và gắn vị trí LSN trong luồng log.
2. **Flush WAL** đưa log cần thiết đến lưu trữ bền vững. Nhiều giao dịch có thể cùng hưởng lợi từ một lần flush, gọi là group commit.
3. **Ghi trang dữ liệu** có thể xảy ra sau. Quy tắc write-ahead buộc WAL liên quan phải đủ bền trước khi trang dữ liệu đã sửa được ghi xuống.

Giả sử trang trên đĩa vẫn có trạng thái PENDING nhưng commit xác nhận đã nằm trong WAL. Khi khởi động sau sự cố, quá trình recovery phát lại các thay đổi cần thiết. Phát lại được dữ liệu vật lý của giao dịch chưa commit cũng không làm nó trở thành đơn hợp lệ, vì cơ chế hiển thị còn xét trạng thái giao dịch.

### Lập kế hoạch phục hồi

Ví dụ cần quay về 09:59 trước lúc xóa nhầm lúc 10:00. Một bản sao nền hoàn tất lúc 08:00 cộng WAL đến 09:59 cho phép dựng môi trường phục hồi nếu chuỗi log đầy đủ. Nếu thiếu đoạn 09:00–09:05 thì log từ 09:06 trở đi không tự lấp khoảng trống đó. Sau khi dựng lại, đối chiếu các đơn hợp lệ phát sinh sau lúc xóa để tránh làm mất chúng.

## Thực hành

```sql
SHOW synchronous_commit;
```

Replica có thay thế backup được không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Lệnh xóa nhầm cũng được sao chép. PITR cần base backup phù hợp và chuỗi WAL được lưu liên tục đến thời điểm đích. Khôi phục ở nơi riêng, kiểm tra dữ liệu trước khi chuyển. RPO là lượng dữ liệu có thể mất tính theo thời gian, RTO là thời gian mục tiêu để phục hồi.

</details>

[Mục lục](README.md) · [Bài tiếp theo](30-vacuum-va-thong-ke.md)
