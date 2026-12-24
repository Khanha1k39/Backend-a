# 5. SELECT và NULL

**Tại sao so sánh với NULL bị mất dòng?**

SQL có TRUE, FALSE và UNKNOWN. WHERE chỉ giữ TRUE. NULL = NULL trả UNKNOWN. Dùng IS NULL để tìm giá trị thiếu và IS DISTINCT FROM để so sánh có xét NULL. Thứ tự logic là FROM, WHERE, GROUP BY, HAVING, xử lý cửa sổ, SELECT, DISTINCT, ORDER BY, LIMIT.

## SQL xử lý một điều kiện chưa biết ra sao?

NULL đánh dấu thông tin thiếu. Hãy tưởng tượng cột payment_id chưa có giá trị. Câu “payment_id có khác 5 không?” chưa đủ dữ liệu để kết luận. SQL giữ trạng thái UNKNOWN thay vì tự suy ra đúng hay sai.

| Biểu thức | Kết quả |
|---|---|
| NULL IS NULL | TRUE |
| NULL = NULL | UNKNOWN |
| TRUE OR UNKNOWN | TRUE |
| FALSE AND UNKNOWN | FALSE |
| NOT UNKNOWN | UNKNOWN |


### Đi theo một dòng qua truy vấn

```sql
SELECT b.id, s.price, COALESCE(s.price, 0) AS display_price
FROM booking b
LEFT JOIN booking_seat s ON s.booking_id = b.id
WHERE s.price IS NULL OR s.price < 80000
ORDER BY b.id;
```

Đơn 1 tạo hai cặp, giá 80000 bị loại còn 70000 đi tiếp. Đơn 2 và 3 bị loại hết. Đơn 4 không có ghế nên LEFT JOIN tạo một dòng phía phải trống, IS NULL giữ lại. Cuối cùng COALESCE chọn giá trị khác NULL đầu tiên để hiển thị 0. Nếu thay bằng WHERE s.price < 80000 thì đơn 4 biến mất trước khi SELECT được xử lý.


### Một lỗi thường gặp trong API

Tham số tìm kiếm bị bỏ trống có thể mang nghĩa “lấy tất cả” hoặc “chỉ lấy dòng thiếu thông tin”. Trường hợp đầu có thể bỏ hẳn điều kiện khi dựng truy vấn. Trường hợp sau cần IS NULL. Dùng cùng một biểu thức cho cả hai sẽ trả sai dữ liệu dù lệnh SQL hợp lệ.

## Thực hành

```sql
SELECT id FROM booking WHERE id NOT IN (1, NULL);
```

Vì sao trả về 0 dòng? Sửa thế nào nếu cần đơn chưa có ghế?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Với id khác 1, điều kiện id <> NULL vẫn UNKNOWN. Dùng SELECT b.id FROM booking b WHERE NOT EXISTS (SELECT 1 FROM booking_seat s WHERE s.booking_id=b.id). Chỉ ra 4.

</details>

[Mục lục](README.md) · [Bài tiếp theo](06-join-va-so-dong-ket-qua.md)
