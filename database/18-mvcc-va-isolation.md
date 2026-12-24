# 18. MVCC và isolation

**Đọc hai lần có luôn giống nhau?**

MVCC cho truy vấn thấy những phiên bản dòng thuộc snapshot của nó. PostgreSQL READ COMMITTED lấy snapshot mới cho từng câu lệnh, cho phép non-repeatable read và phantom. READ UNCOMMITTED hoạt động như READ COMMITTED. REPEATABLE READ giữ snapshot từ câu truy vấn dữ liệu đầu tiên và ngăn cả phantom trong PostgreSQL, vẫn có thể write skew.

## Một bản ghi có thể có nhiều phiên bản

Trong PostgreSQL, UPDATE thường tạo phiên bản dòng mới. Phiên bản cũ vẫn còn cho truy vấn cần đọc lịch sử gần đó. Mỗi snapshot mang thông tin để xét thay đổi nào đã được commit và giao dịch nào còn đang chạy tại mốc quan sát. Nhờ vậy người đọc thông thường không phải chờ người ghi hoàn tất để xem dữ liệu cũ.

### Dự đoán kết quả theo dòng thời gian

| Mốc | A | B |
|---|---|---|
| 1 | Đọc đơn 2 thấy PENDING | |
| 2 | | Đổi thành CONFIRMED, chưa commit |
| 3 | Đọc lại vẫn thấy PENDING | |
| 4 | | COMMIT |
| 5 | Đọc lần nữa | |

Mốc 3 minh họa việc tránh **dirty read**, tức đọc dữ liệu chưa commit. Tại mốc 5, nếu A dùng READ COMMITTED sẽ thấy CONFIRMED. Đây là **non-repeatable read**. Nếu thay bằng truy vấn đếm số đơn CONFIRMED rồi B thêm một đơn thỏa điều kiện, tập dòng thay đổi được gọi là **phantom**.

### Ghi trên dữ liệu vừa đổi

Tại READ COMMITTED, nếu UPDATE của A phải chờ B đang sửa cùng dòng, sau khi B commit PostgreSQL có thể kiểm tra lại WHERE trên phiên bản mới. Vì vậy điều kiện status = 'PENDING' trong UPDATE có tác dụng quan trọng. Tại REPEATABLE READ, cố ghi dòng bị thay đổi kể từ snapshot có thể gây lỗi thay vì tiếp tục với dữ liệu mới.

## Thực hành

```sql
SHOW transaction_isolation;
```

Hai bác sĩ mỗi người thấy còn hai người trực rồi tự rút ở hai dòng khác nhau. Đâu là lỗi?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Hai transaction có thể cùng commit ở REPEATABLE READ vì ghi hai dòng khác nhau, cuối cùng không ai trực. SERIALIZABLE có thể hủy một giao dịch với 40001. Retry toàn bộ giao dịch trên snapshot mới, đọc lại điều kiện và giới hạn số lần. Thử lab hai phiên bên dưới.

</details>

## Lab hai phiên

Mở hai cửa sổ psql vào cùng DB lab riêng. Bảng tạm ở bài trước chỉ hiện trong một phiên. Chạy ở A với auto-commit, rồi dùng cả A và B. Nếu chạy lại hãy chọn tên mới cho bảng.

```sql
CREATE TABLE cinema_race(id int PRIMARY KEY, state text);
INSERT INTO cinema_race VALUES(1,'free'),(2,'free');
```

1. A chạy `BEGIN ISOLATION LEVEL READ COMMITTED; SELECT * FROM cinema_race;`
2. B chạy `UPDATE cinema_race SET state='paid' WHERE id=1;` rồi commit nếu đang mở giao dịch.
3. A đọc lại và thấy paid. Chạy COMMIT.
4. A chạy `BEGIN ISOLATION LEVEL REPEATABLE READ; SELECT * FROM cinema_race;`
5. B đổi dòng 1 về free và commit. A đọc vẫn thấy paid cho đến khi kết thúc giao dịch. Nếu A thử UPDATE dòng 1 lúc này có thể nhận lỗi serialization. Kết thúc bằng ROLLBACK.
6. Khi xong cả hai phiên, A chạy `DROP TABLE cinema_race;` trên bảng lab vừa tạo.

[Mục lục](README.md) · [Bài tiếp theo](19-khoa-bi-quan-va-khoa-lac-quan.md)
