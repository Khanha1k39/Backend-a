# 31. Partition và vòng đời dữ liệu

**Khi nào chia bảng theo tháng?**

Range partition định tuyến dòng theo khoảng, planner có thể bỏ phân vùng ngoài điều kiện. Hữu ích khi báo cáo theo ngày và cần loại cả tháng dữ liệu cũ. Mỗi partition có index riêng. Quá nhiều partition làm tăng chi phí lập kế hoạch.

## Một tên bảng, nhiều nơi lưu dữ liệu

Bảng cha partitioned mô tả cấu trúc và luật định tuyến. Dòng nằm ở bảng con. Ứng dụng có thể truy vấn qua bảng cha, PostgreSQL xác định những partition nào còn có khả năng chứa kết quả.

### Vẽ ranh giới bằng ba dòng

| Ngày | Vùng [01/01,01/02) | Vùng [01/02,01/03) |
|---|---|---|
| 31 tháng 1 | nhận | bỏ qua |
| 1 tháng 2 | bỏ qua | nhận |
| 1 tháng 3 | bỏ qua | bỏ qua |

Nếu không có DEFAULT partition và cũng chưa tạo vùng tháng 3, dòng cuối bị từ chối. DEFAULT có thể tiếp nhận dữ liệu ngoài dự kiến, nhưng lúc thêm vùng tháng 3 cần xử lý dữ liệu trùng phạm vi đã nằm trong DEFAULT.

### So sánh ba cách chia

RANGE hợp log theo tháng vì có thể tách nguyên tháng ra lưu trữ. LIST gom theo tập giá trị như thị trường hoặc vùng kinh doanh. HASH dùng phần dư của hàm băm để phân bố, khó loại cả một tháng chỉ bằng thao tác trên một partition.

### Dấu hiệu pruning hoạt động

Khi đọc plan, kiểm tra tên bảng con thực sự xuất hiện, Subplans Removed hoặc các nhánh never executed trong ngữ cảnh tham số. Nếu chỉ lọc theo user_id mà partition theo ngày, DB vẫn có thể phải hỏi mọi tháng. Với endpoint tra cứu lịch sử, thử thêm khoảng ngày mà sản phẩm cho phép và so số partition truy cập.

## Thực hành

```sql
CREATE TEMP TABLE logs_demo(id int,d date) PARTITION BY RANGE(d);
CREATE TEMP TABLE logs_jan PARTITION OF logs_demo FOR VALUES FROM ('2026-01-01') TO ('2026-02-01');
EXPLAIN SELECT * FROM logs_demo WHERE d='2026-01-10';
```

Chia sold_seat theo sold_at có ảnh hưởng gì?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

UNIQUE trên bảng cha phân vùng PostgreSQL cần chứa các cột partition key. Thêm sold_at vào khóa duy nhất sẽ cho phép bán cùng ghế ở hai thời điểm. Cân nhắc phân vùng theo showtime_id hoặc giữ bảng kiểm soát duy nhất riêng. Thử dự đoán insert ngày 1 tháng 2 khi chưa có partition tương ứng.

</details>

[Mục lục](README.md) · [Bài tiếp theo](32-replication-sharding-va-consistency.md)
