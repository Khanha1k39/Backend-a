# 8. Subquery CTE và phép tập hợp

**Làm sao tìm đơn lệch tiền kể cả khi thiếu ghế?**

CTE đặt tên kết quả trung gian. PostgreSQL có thể đưa CTE chỉ đọc dùng một lần vào truy vấn chính. EXISTS kiểm tra có dòng, scalar subquery phải trả tối đa một dòng một cột. UNION bỏ bản ghi trùng, UNION ALL giữ tất cả. EXCEPT lấy phần chênh lệch.

## Chia một bài toán thành nhiều kết quả nhỏ

Truy vấn con trả về một giá trị có thể đứng ở nơi dùng biểu thức. Nếu nó không trả dòng nào, kết quả scalar là NULL. Nếu có nhiều dòng, DB báo lỗi vì không biết chọn giá trị nào. Khi truy vấn con dùng cột của dòng ngoài, ta gọi đó là truy vấn tương quan.

### Tìm đơn đắt hơn mức trung bình của chính người mua

```sql
SELECT b.id, b.total_amount
FROM booking b
WHERE b.total_amount > (
    SELECT avg(x.total_amount)
    FROM booking x
    WHERE x.user_id = b.user_id
);
```

Với An, trung bình là 115000 nên chỉ đơn 1 được chọn. Bình và Chi mỗi người có một đơn, số tiền bằng trung bình của chính họ. Thử đổi dấu > thành >= rồi dự đoán số dòng. Để viết bằng CTE, tính bảng (user_id, avg_amount) một lần theo nhóm, đặt tên là averages, sau đó nối với booking theo user_id. Hai cách mô tả cùng câu hỏi. Xem loops trong plan nếu muốn biết DB thực sự lặp bao nhiêu lần.

### Khi hai nguồn có cùng cấu trúc

UNION ghép theo vị trí cột rồi loại các dòng giống nhau trên toàn bộ cột kết quả. INTERSECT tìm phần giao. EXCEPT có hướng, A trừ B khác B trừ A. Khi so sánh mã đơn bán với mã ngân hàng, chạy cả hai chiều để thấy cả trường hợp đã thu tiền thiếu vé và có vé thiếu thanh toán.

## Thực hành

```sql
WITH totals AS (SELECT booking_id,sum(price) amount FROM booking_seat GROUP BY booking_id) SELECT b.id FROM booking b LEFT JOIN totals t ON t.booking_id=b.id WHERE b.total_amount<>coalesce(t.amount,0);
```

Nếu đơn 4 có tổng bằng 0 thì còn phát hiện thiếu ghế không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Không. Thêm OR t.booking_id IS NULL nếu thiếu ghế luôn là lỗi. Với dữ liệu gốc chỉ có đơn 4 lệch. Thử viết lại bằng subquery tương quan rồi so sánh execution plan.

</details>

[Mục lục](README.md) · [Bài tiếp theo](09-window-function.md)
