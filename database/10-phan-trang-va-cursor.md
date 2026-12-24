# 10. Phân trang và cursor

**Vì sao trang sau lặp đơn?**

OFFSET vẫn phải đi qua các dòng bị bỏ. Nếu có đơn mới chen lên đầu, vị trí dòng dịch chuyển. Keyset dùng chính các giá trị sắp xếp cuối trang trước. Cần thứ tự duy nhất và cột ổn định. Cursor phải giữ đủ độ chính xác timestamp và cùng điều kiện lọc.

## Trang dữ liệu là một đoạn của thứ tự nào?

Nếu chỉ ORDER BY created_at, đơn 2 và 3 bằng nhau. DB có quyền trả chúng theo cả hai thứ tự. Khi hai request dùng plan khác nhau, một đơn có thể xuất hiện ở cả hai trang kể cả khi dữ liệu đứng yên.

### Mô phỏng một lần tải thêm

Giả sử thứ tự là 4,3,2,1 và kích thước trang bằng 2. Client vừa nhận 4,3. Trong lúc đọc, một đơn 5 được thêm lên đầu. Danh sách trở thành 5,4,3,2,1. OFFSET 2 bỏ 5 và 4, trả lại 3 và 2. Cursor giữ mốc của đơn 3 nên đi tiếp đến 2 và 1.

Với thứ tự giảm dần cả hai cột, điều kiện so cặp trong bài thực hành tương đương biểu thức sau.

```sql
WHERE created_at < :lastTime
   OR (created_at = :lastTime AND id < :lastId)
```

Đây là mẫu tham số cho ứng dụng. Khi có thêm điều kiện người dùng, bọc toàn bộ biểu thức OR trong ngoặc trước khi ghép AND user_id = :currentUser.

### Thiết kế API

Đọc size + 1 dòng để biết còn trang sau. Trả đúng size dòng và lấy cursor từ dòng cuối **đã trả**. Nếu dùng dòng dư làm mốc sẽ mất một đơn. Spring Data Page thường cần thêm COUNT cho tổng số trang, Slice phù hợp khi chỉ hỏi còn trang sau. Cursor theo updated_at có thể bỏ sót dòng bị sửa và đổi vị trí. Xuất báo cáo cần ảnh chụp nhất quán phải tính đến snapshot riêng.

## Thực hành

```sql
SELECT id,created_at FROM booking WHERE (created_at,id)<('2026-01-02 09:00+07'::timestamptz,3) ORDER BY created_at DESC,id DESC LIMIT 2;
```

Trang đầu là 4,3. Nếu chỉ so thời gian thì sao?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Mất đơn 2 vì cùng giờ với 3. So cặp trả 2,1. Với lịch sử cá nhân thêm user_id vào WHERE và cân nhắc index (user_id,created_at DESC,id DESC). OFFSET hợp khi cần nhảy trực tiếp đến trang nhỏ.

</details>

[Mục lục](README.md) · [Bài tiếp theo](11-insert-update-delete-va-upsert.md)
