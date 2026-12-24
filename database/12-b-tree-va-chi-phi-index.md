# 12. B-tree và chi phí index

**Tại sao index giúp đọc nhưng làm chậm ghi?**

B-tree lưu khóa có thứ tự. Từ gốc đi qua các trang trung gian đến lá, tìm vị trí bắt đầu rồi đọc dải khóa. PostgreSQL thường phải đến bảng chính (heap) để lấy dữ liệu và kiểm tra khả năng nhìn thấy phiên bản dòng. Khi thêm dòng, mỗi index liên quan cần cập nhật và có thể tách trang.

## Tại sao tìm đúng một dòng vẫn tốn thời gian?

PostgreSQL đọc dữ liệu theo trang, thường 8 KiB. Trong heap, vị trí lưu dòng không nhất thiết theo thứ tự khóa. Khi tìm một khách giữa hàng triệu đơn, quét tuần tự có thể phải đọc gần như toàn bộ trang dù chỉ trả ba dòng.

### Đi qua cây bằng một ví dụ

```text
               [m]
            /       \
       [an,binh]   [nam,vy]
          |
        an -> trang 42, mục 3
        an -> trang 86, mục 1
```

Đây là sơ đồ giản lược. Khóa an nhỏ hơn m đưa ta sang nhánh trái. Ở lá, mỗi tham chiếu chỉ đến một vị trí vật lý. Các trang lá liên kết để tiếp tục đọc một khoảng mà không quay về gốc cho từng dòng. Cây cân bằng giữ số tầng nhỏ ngay cả khi thêm nhiều khóa.


### Phân biệt tìm khóa và lấy dữ liệu

Nếu cần total_amount mà index chỉ giữ user_id và created_at thì vẫn phải lấy giá từ heap. Có thể thêm INCLUDE(total_amount) để cung cấp dữ liệu trả về ở lá. Cột INCLUDE không tham gia tìm đường trên cây. Nếu cập nhật số tiền liên tục, việc lưu thêm cột này làm index phải thay đổi thường xuyên hơn.

Một khách có 3 đơn trong 1 triệu dòng là trường hợp chọn lọc cao. Một trạng thái khớp 900000 dòng khiến chi phí lấy nhiều trang heap có thể lớn hơn quét tuần tự. Vì thế hãy nhìn tỷ lệ dòng cần đọc và số trang bị chạm, ngoài số lượng giá trị khác nhau của cột.

## Thực hành

```sql
EXPLAIN SELECT created_at FROM booking WHERE user_id='an' ORDER BY created_at DESC;
```

Có index mà thấy Seq Scan thì có lỗi không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Bốn dòng có thể nằm trên một trang. Đọc cả trang rẻ hơn đi qua index. Index Only Scan cần đủ cột trong index và vẫn có thể đọc heap nếu visibility map chưa xác nhận trang. Xem Heap Fetches khi chạy ANALYZE.

</details>

[Mục lục](README.md) · [Bài tiếp theo](13-index-ghep-va-index-mot-phan.md)
