# Thi thử Java Backend 2 năm · 60 phút

Nạp [lab.sql](lab.sql) trong phiên mới. Đặt đồng hồ, tắt gợi ý IDE. Mỗi câu 2 điểm, 1 điểm cho kết quả đúng và 1 điểm cho giải thích hoặc trường hợp biên. Ghi âm phần trả lời miệng để nghe lại.

## 20 phút viết SQL

1. Liệt kê mọi đơn và số ghế kể cả đơn chưa có ghế.
2. Tính doanh thu đã bán theo suất, chỉ giữ suất trên 200000. Tính cả CHECKED_IN.
3. Lấy tối đa hai đơn mới nhất mỗi người và xử lý thời gian trùng.
4. Tìm người có đơn nhưng chưa có lần mua thành công nào.

## 20 phút hỏi sâu

5. Chọn index cho lịch sử đơn theo người, mới nhất trước. Chứng minh bằng plan.
6. Mô tả hai phiên cùng mua A1 và kết quả nếu phiên đầu rollback.
7. Phân biệt version conflict và deadlock. Khi nào nên retry?

## 20 phút xử lý sự cố

8. API lấy trang 20 đơn sinh 21 query. Sửa thế nào và đo lại gì?
9. Relay vừa gửi Kafka xong thì process chết. Vẽ trạng thái DB và cách consumer chống lặp.
10. Hikari hết connection, DB CPU thấp. Nêu ba phép đo và một thay đổi có thể kiểm chứng.

<details>
<summary>Mở sau khi thi · Đáp án</summary>

```sql
SELECT b.id,count(s.seat_code) FROM booking b LEFT JOIN booking_seat s
 ON b.id=s.booking_id GROUP BY b.id ORDER BY b.id;

SELECT showtime_id,sum(total_amount) FROM booking
 WHERE status IN ('CONFIRMED','CHECKED_IN')
 GROUP BY showtime_id HAVING sum(total_amount)>200000;

WITH r AS (
 SELECT id,user_id,row_number() OVER
 (PARTITION BY user_id ORDER BY created_at DESC,id DESC) AS pos FROM booking
)
SELECT user_id,id FROM r WHERE pos<=2 ORDER BY user_id,pos;

SELECT user_id FROM booking
GROUP BY user_id HAVING count(*) FILTER
 (WHERE status IN ('CONFIRMED','CHECKED_IN'))=0;
```

1. Số ghế 2,1,1,0. COUNT(*) sẽ đếm dòng NULL của đơn 4.
2. Suất 10 có 240000. Cộng từ bảng đơn để tránh nhân tiền theo ghế.
3. An có 2 rồi 1, binh có 3, chi có 4. ID phá hòa.
4. Chỉ chi. Người chưa tạo đơn cần bảng người dùng riêng để tìm.
5. (user_id,created_at DESC,id DESC). Đo buffers, số dòng và sort trên dữ liệu đủ lớn. Bốn dòng có thể dùng Seq Scan.
6. UNIQUE theo suất và ghế. B chờ, A rollback thì B có thể commit. A commit thì B gặp 23505 với INSERT thường.
7. Version cũ khiến UPDATE không khớp, phải xét lại nghiệp vụ. Deadlock là vòng chờ, retry cả transaction nếu an toàn.
8. Xác nhận SQL lấy ghế lặp theo ID. Phân trang ID rồi tải ghế theo tập ID, kiểm tra số query gồm cả count nếu có và đủ ghế mỗi đơn.
9. published_at có thể vẫn NULL. Dùng mã sự kiện duy nhất và cập nhật nghiệp vụ trong cùng transaction xử lý.
10. Xem pending, thời gian mượn kết nối, pg_stat_activity và blockers. Dời HTTP ra ngoài transaction nếu nghiệp vụ cho phép rồi so p95 ở cùng tải.

</details>

## Tự đánh giá

Mốc tự luyện đề xuất là 16/20, làm được câu 1, 2, 6 và tự chạy lại lab tranh ghế. Nếu sai SQL, viết thêm dữ liệu khiến câu cũ sai. Nếu sai phần sự cố, ghi rõ giả thuyết, phép đo và kết quả bác bỏ giả thuyết. Điểm này dùng để chọn bài ôn, mỗi công ty có tiêu chí tuyển riêng.

[Quay lại mục lục](README.md)
