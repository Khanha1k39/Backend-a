# 9. Window function

**Lấy đơn mới nhất của từng người thế nào?**

GROUP BY gộp dòng. Hàm cửa sổ giữ từng dòng và tính trên nhóm PARTITION BY. ROW_NUMBER đánh số riêng, RANK cho đồng hạng và nhảy số, DENSE_RANK cho đồng hạng liên tục. Lọc theo số thứ tự ở truy vấn ngoài.

## Cửa sổ gồm những dòng nào?

Hãy tưởng tượng mỗi dòng có một nhóm hàng xóm để tính toán. PARTITION BY xác định nhóm, ORDER BY bên trong OVER xác định thứ tự xét, frame quy định phần nhóm dùng cho phép tổng hợp tại dòng hiện tại. ORDER BY ngoài cùng quyết định cách trình bày kết quả.

### Hai đơn được tạo cùng lúc

```sql
SELECT id, total_amount,
       sum(total_amount) OVER (ORDER BY created_at) AS by_time,
       sum(total_amount) OVER (
           ORDER BY created_at,id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW
       ) AS by_row
FROM booking
ORDER BY created_at,id;
```

| id | by_time | by_row |
|---|---:|---:|
| 1 | 150000 | 150000 |
| 2 | 320000 | 230000 |
| 3 | 320000 | 320000 |
| 4 | 400000 | 400000 |

Với ORDER BY thời gian, frame mặc định của SUM bao gồm cả các dòng đồng hạng với dòng hiện tại. Đơn 2 và 3 thấy nhau. Cột cuối chỉ đi đến dòng đang xét theo thứ tự duy nhất. Đây là tổng giá trị tất cả đơn trong lab, bao gồm cả đơn hết hạn.

### Nhìn sang dòng bên cạnh

LAG(created_at) OVER (PARTITION BY user_id ORDER BY created_at,id) lấy thời điểm đơn trước của cùng người. Trừ nó khỏi created_at hiện tại để biết khoảng cách giữa hai lần đặt. Đơn đầu mỗi người có kết quả NULL. LEAD đi theo hướng ngược lại.

## Thực hành

```sql
WITH ranked AS (SELECT id,user_id,row_number() OVER(PARTITION BY user_id ORDER BY created_at DESC,id DESC) rn FROM booking) SELECT id FROM ranked WHERE rn=1 ORDER BY id;
```

Kết quả nào? Nếu hai đơn cùng thời điểm thì sao?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

2, 3, 4. id làm tiêu chí phụ để chọn ổn định. Muốn lấy tất cả đơn cùng thời điểm mới nhất thì dùng RANK chỉ theo created_at. Để tính tổng lũy kế từng dòng, dùng SUM(total_amount) OVER(ORDER BY created_at,id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW).

</details>

[Mục lục](README.md) · [Bài tiếp theo](10-phan-trang-va-cursor.md)
