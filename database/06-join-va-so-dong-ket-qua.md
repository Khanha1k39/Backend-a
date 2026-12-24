# 6. JOIN và số dòng kết quả

**Vì sao danh sách đơn bị lặp?**

INNER JOIN sinh một dòng cho mỗi cặp khớp. LEFT JOIN giữ cả bên trái thiếu cặp, điền NULL bên phải. Điều kiện ở ON quyết định cặp khớp, WHERE lọc sau khi ghép. CROSS JOIN tạo mọi cặp. Khi ghép hai tập con có 2 ghế và 3 lần thanh toán có thể sinh 6 dòng.

## Tự thực hiện JOIN bằng giấy

Hãy coi JOIN là thao tác tìm các cặp phù hợp theo điều kiện ON. Trước khi nghĩ đến tốc độ, hãy vẽ các cặp có thể xuất hiện. Trong lab, booking có 4 dòng và booking_seat có 4 dòng. Nếu ghép mọi cặp ta có 16 khả năng. Kiểm tra b.id = s.booking_id còn 4 cặp. Đây là cách suy luận về kết quả, DB có thể chọn thuật toán khác để tính nhanh hơn.

### Từ 4 cặp đến 5 dòng

| Đơn | Ghế khớp | INNER JOIN | LEFT JOIN |
|---|---|---:|---:|
| 1 | A1, A2 | 2 | 2 |
| 2 | B1 | 1 | 1 |
| 3 | B2 | 1 | 1 |
| 4 | không có | 0 | 1 |

RIGHT JOIN giữ phía phải, có thể đổi thứ tự hai bảng để đọc thành LEFT JOIN. FULL OUTER JOIN giữ dòng thiếu cặp ở cả hai bên, hữu ích khi đối soát hai nguồn độc lập như danh sách giao dịch từ ngân hàng và hệ thống.

### Chọn JOIN hay EXISTS

```sql
SELECT b.id
FROM booking b
WHERE EXISTS (
    SELECT 1 FROM booking_seat s
    WHERE s.booking_id = b.id AND s.price >= 70000
);
```

Đơn 1 xuất hiện đúng một lần dù cả A1 và A2 đều thỏa. EXISTS chỉ cần câu trả lời có hay không. Nếu cần in từng mã ghế, JOIN cho ta thông tin chi tiết đó. DISTINCT đặt sau JOIN có thể vô tình gộp hai đơn khác nhau khi chỉ chọn tên người mua.

## Thực hành

```sql
SELECT b.id,s.seat_code FROM booking b LEFT JOIN booking_seat s ON s.booking_id=b.id AND s.price>=80000 ORDER BY b.id;
```

Chuyển điều kiện giá xuống WHERE thì mất đơn nào?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Mất đơn 4 vì NULL >= 80000 là UNKNOWN. Bản gốc cho 4 dòng gồm 1/A1, 2/B1, 3/B2, 4/NULL. Nếu chỉ hỏi có ghế đủ giá hay không, dùng EXISTS để giữ một dòng mỗi đơn.

</details>

[Mục lục](README.md) · [Bài tiếp theo](07-group-by-va-doanh-thu.md)
