# 7. GROUP BY và doanh thu

**Tại sao dashboard báo doanh thu cao hơn thực tế?**

WHERE lọc dòng trước khi gom, HAVING lọc nhóm sau khi tính. COUNT(*) đếm dòng, COUNT(cột) bỏ NULL. SUM trên tập rỗng trả NULL. Quy ước lab tính cả CONFIRMED và CHECKED_IN là đã bán, tách riêng từng loại tiền trong dữ liệu thật.

## Từ các dòng chi tiết đến một con số

Aggregate là phép tính trên tập dòng. Không có GROUP BY, toàn bộ đầu vào được xem như một nhóm cho truy vấn tổng hợp. Có GROUP BY, mỗi tổ hợp khóa hình thành một nhóm. Khi gom theo showtime_id, cùng một suất có nhiều user_id, vì vậy việc chọn một user_id bất kỳ làm tên đại diện cho nhóm sẽ mơ hồ.

### Tự lập bảng trung gian

```sql
SELECT showtime_id, count(*) AS all_orders,
       count(*) FILTER (WHERE status IN ('CONFIRMED','CHECKED_IN')) AS paid,
       sum(total_amount) FILTER (WHERE status IN ('CONFIRMED','CHECKED_IN')) AS revenue
FROM booking
GROUP BY showtime_id
ORDER BY showtime_id;
```

| Suất | Đơn | Đã bán | Doanh thu |
|---|---:|---:|---:|
| 10 | 3 | 2 | 240000 |
| 11 | 1 | 0 | NULL |

FILTER chỉ chọn dòng cho phép tính đứng trước nó. Nếu chuyển điều kiện trạng thái xuống WHERE thì suất 11 biến mất hoàn toàn. Dùng COALESCE quanh SUM nếu báo cáo cần số 0. Thêm HAVING count(*) >= 2 nếu chỉ quan tâm suất có từ hai đơn trở lên.

### Trung bình của nhóm

Suất 10 có ba đơn, suất 11 có một đơn. Lấy trung bình của hai giá trị trung bình sẽ cho hai suất trọng số bằng nhau. Nếu muốn trung bình trên mỗi đơn thì lấy tổng tiền tất cả đơn chia tổng số đơn cùng phạm vi. Khi phỏng vấn, hãy nói rõ mẫu số trước khi viết AVG.

## Thực hành

```sql
SELECT b.showtime_id,sum(b.total_amount) FROM booking b JOIN booking_seat s ON s.booking_id=b.id WHERE b.status IN ('CONFIRMED','CHECKED_IN') GROUP BY b.showtime_id;
```

Vì sao ra 390000? Hãy sửa để ra 240000.

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Đơn 1 bị cộng hai lần. Bỏ JOIN khi cộng tiền đơn. Nếu cần số ghế, gom booking_seat theo booking_id trước rồi mới nối. SUM(DISTINCT total_amount) sẽ bỏ nhầm hai đơn khác nhau có cùng giá.

</details>

[Mục lục](README.md) · [Bài tiếp theo](08-subquery-cte-va-phep-tap-hop.md)
