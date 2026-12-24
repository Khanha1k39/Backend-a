# 11. INSERT UPDATE DELETE và UPSERT

**Làm thế nào để hai worker không cùng đổi trạng thái thành công?**

Đọc PENDING rồi update chỉ theo id tạo khoảng trống cho worker khác. Đưa trạng thái kỳ vọng vào WHERE để DB kiểm tra ngay lúc ghi. RETURNING trả dòng thực sự bị thay đổi. DELETE xóa dòng phù hợp, TRUNCATE lấy khóa mạnh trên bảng và không chạy trigger DELETE từng dòng.

## Một lệnh ghi tác động đến dòng nào?

INSERT tạo dòng, UPDATE tính giá trị mới từ dòng đang có, DELETE loại dòng thỏa điều kiện. Hãy đọc lệnh ghi bằng ba câu hỏi. Dòng nào được chọn? Điều gì thay đổi? Ứng dụng nhận được bằng chứng gì sau thay đổi?

### Tại sao bộ đếm bị mất một lượt?

Hai request cùng lấy số 5 về Java, cùng cộng 1 rồi ghi 6. DB đã xử lý hai lần ghi nhưng kết quả chỉ tăng một. Với một bộ đếm độc lập, dùng UPDATE ... SET value = value + 1 để máy chủ tính trên dòng được cập nhật. Với đặt vé, phép đổi trạng thái còn cần điều kiện đầu vào.
```sql
BEGIN;
UPDATE booking
SET status = 'CONFIRMED', version = version + 1
WHERE id = 2 AND status = 'PENDING'
RETURNING id, status, version;
ROLLBACK;
```

Dòng trả về là 2, CONFIRMED, 1. Nếu nhận 0 dòng, có thể id sai hoặc trạng thái đã đổi. Nếu cần phân biệt hai nguyên nhân cho người dùng, đọc lại có kiểm tra quyền. Giá trị RETURNING có trước khi commit, vì vậy đừng dùng nó để kết luận thay đổi đã bền vững.

### Phân biệt hai kiểu xử lý trùng

Một bản ghi tổng hợp số lượt xem có thể nhận ON CONFLICT ... DO UPDATE để cộng dồn. Một yêu cầu mua được gửi lại do mạng chậm cần trả kết quả lần đầu. Nếu cứ cộng dồn ở lần gửi lại, hệ thống sẽ tính phí hai lần. Hãy xác định khóa của hành động trước khi chọn cách xử lý.

## Thực hành

```sql
BEGIN;
UPDATE booking SET status='EXPIRED',version=version+1 WHERE id=2 AND status='PENDING' RETURNING id;
UPDATE booking SET status='CONFIRMED' WHERE id=2 AND status='PENDING' RETURNING id;
ROLLBACK;
```

Lần hai trả gì? Khi nào dùng UPSERT?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Lần hai trả 0 dòng. Kiểm tra số dòng trước khi phát sự kiện. Với khóa duy nhất, INSERT ... ON CONFLICT DO NOTHING giúp nhận biết trùng qua RETURNING. DO UPDATE chỉ phù hợp khi quy tắc nghiệp vụ cho phép sửa bản ghi hiện có.

</details>

[Mục lục](README.md) · [Bài tiếp theo](12-b-tree-va-chi-phi-index.md)
