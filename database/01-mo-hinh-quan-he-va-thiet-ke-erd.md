# 1. Mô hình quan hệ và thiết kế ERD

**Một dòng đại diện cho gì?**

Một booking là một đơn của một người cho một suất. Một booking_seat là một ghế trong đơn. Quan hệ 1:N đặt khóa ngoại ở phía N. Quan hệ N:N giữa đơn và ghế vật lý cần bảng liên kết vì giá thuộc về lần đặt. Trước khi viết SQL hãy nói rõ một dòng kết quả là đơn hay ghế.

## Từ một chiếc vé đến ba bảng

Khách An chọn A1 và A2 cho suất 10, thanh toán một lần. Khi hỏi “An đặt mấy lần?” ta đếm đơn. Khi hỏi “Cần in bao nhiêu vé?” ta đếm ghế. Hai câu hỏi cùng nói về một lần mua nhưng cần hai đơn vị đếm khác nhau. Đơn vị mà một dòng biểu diễn gọi là **độ chi tiết** (grain).

Cơ sở dữ liệu quan hệ tổ chức dữ liệu thành bảng. Mỗi cột có miền giá trị, mỗi dòng mô tả một sự kiện hoặc đối tượng. SQL cho phép dòng trùng nếu chưa có ràng buộc và không đảm bảo thứ tự khi thiếu ORDER BY. Vì vậy ta cần chọn khóa để phân biệt các dòng.

### Đọc sơ đồ từ hai chiều

```text
booking                        booking_seat
id  user_id  showtime_id       booking_id  seat_code  price
1   an       10           ─┬─  1           A1         80000
                           └─  1           A2         70000
```

Từ trái sang phải, đơn 1 có hai ghế. Từ phải sang trái, mỗi dòng ghế tìm về đúng một đơn nhờ booking_id. Nếu thêm A3 chỉ cần thêm dòng con. Nếu thêm một lần đặt của An, ta tạo đơn mới có id khác.

Quan hệ **1:1** có thể biểu diễn bằng FK kèm UNIQUE ở bảng phụ. **1:N** cho phép nhiều dòng con tham chiếu một cha. **N:N** cần bảng trung gian, ví dụ nhiều phim có nhiều thể loại, movie_genre(movie_id, genre_id). Cặp khóa này ngăn gắn cùng thể loại hai lần.

### Thử thay đổi yêu cầu

Rạp có hai phòng đều có A1. Một mã ghế chỉ có nghĩa trong phạm vi phòng. Còn quyền mua A1 lại phụ thuộc suất chiếu. Vì vậy, khi thiết kế hãy hỏi “duy nhất trong phạm vi nào?”. Đơn 4 trong lab có 0 ghế. FK từ ghế về đơn kiểm tra được cha tồn tại, nhưng không ép mỗi cha phải có ít nhất một con. Muốn xác nhận đơn hợp lệ, bước chốt cần kiểm tra thêm điều kiện này.

## Thực hành

```sql
SELECT booking_id, count(*) FROM booking_seat GROUP BY booking_id;
```

Đơn 1 có hai dòng. Nếu lưu A1,A2 trong một chuỗi thì mất gì?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Khó ràng buộc duy nhất từng ghế, tính giá riêng và join theo mã. Tách dòng cho phép DB kiểm tra từng cặp khóa.

</details>

[Mục lục](README.md) · [Bài tiếp theo](02-khoa-va-rang-buoc-toan-ven.md)
