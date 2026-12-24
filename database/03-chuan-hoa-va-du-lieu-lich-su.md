# 3. Chuẩn hóa và dữ liệu lịch sử

**Đổi tên phim có nên đổi vé cũ?**

1NF yêu cầu mỗi thuộc tính chứa một giá trị theo miền đã chọn. 2NF loại phụ thuộc một phần vào khóa ứng viên ghép. 3NF xử lý phụ thuộc bắc cầu gây lặp. Ví dụ với khóa (booking_id,seat_code), user_id chỉ phụ thuộc booking_id nên đặt ở bảng cha. Nếu lưu cả tên rạp hiện tại ở từng đơn thì đổi tên phải cập nhật nhiều nơi.

## Tách bảng bằng phụ thuộc hàm

Nói X → Y nghĩa là biết X thì xác định duy nhất Y theo quy tắc nghiệp vụ. Chẳng hạn mỗi đơn thuộc một người nên booking_id → user_id. Một người có thể đặt nhiều lần, chiều ngược lại không đúng. Suy luận này phải đúng cả với dữ liệu ngày mai.

### Từ hóa đơn phẳng đến 3NF

Giả sử có bảng vé gồm (booking_id, seat_code, user_id, user_email_hien_tai, price), khóa là cặp đầu. An mua hai ghế nên email bị lặp. Khi sửa một dòng và quên dòng kia, cùng người có hai email. Xóa vé cuối còn có thể làm mất thông tin khách.

1. **1NF** — Mỗi ô chứa một giá trị thuộc miền đã chọn. Để truy vấn từng ghế, tách danh sách A1,A2 thành hai dòng.
2. **2NF** — Thuộc tính ngoài khóa phải phụ thuộc đầy đủ vào từng khóa ứng viên. Tách user_id ra bảng đơn vì chỉ cần booking_id đã biết người mua. Để price ở chi tiết vì hai ghế có thể khác giá.
3. **3NF** — Nếu user_id xác định email hiện tại thì lưu email đó trong bảng người dùng. Chính xác hơn, với mỗi phụ thuộc không tầm thường X → A, X phải là siêu khóa hoặc A thuộc một khóa ứng viên.

### Khi nào nên giữ bản sao?

Email nhận vé vào lúc thanh toán có thể khác email tài khoản hôm nay. Đặt tên như email_at_purchase giúp người đọc biết giá trị nào cần giữ. Với total_amount lưu sẵn, hãy chỉ rõ công thức, lúc tính lại và cách phát hiện lệch. Đây là chi phí phải trả để đọc nhanh số tổng.

## Thực hành

```sql
SELECT b.id,b.total_amount,sum(s.price) FROM booking b JOIN booking_seat s ON s.booking_id=b.id GROUP BY b.id,b.total_amount;
```

Tại sao dự án vẫn lưu movie_title và price?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Tên lúc mua và giá đã chốt có ý nghĩa lịch sử. Xác định lúc chụp dữ liệu và quy tắc sửa sai. Tổng giá ghế bằng tổng đơn trong lab có ghế, nhưng khi thêm voucher cần tính cả giảm giá.

</details>

[Mục lục](README.md) · [Bài tiếp theo](04-kieu-du-lieu-va-thoi-gian.md)
