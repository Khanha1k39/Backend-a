# 2. Khóa và ràng buộc toàn vẹn

**Vì sao có id rồi vẫn cần UNIQUE?**

PK định danh dòng, bắt buộc khác NULL và duy nhất. Khóa nghiệp vụ diễn đạt điều kiện thực tế. FK đảm bảo dòng cha tồn tại. PostgreSQL tạo index cho PK và UNIQUE nhưng không tự tạo index ở phía con cho FK. CHECK chỉ loại kết quả false nên cần thêm NOT NULL nếu cấm thiếu giá.

## Ai chịu trách nhiệm giữ dữ liệu đúng?

Giả sử hai tiến trình cùng đọc kết quả “chưa có vé”. Mỗi tiến trình đều có lý do để ghi. Kiểm tra trong Java giúp trả lỗi sớm, còn constraint là quy tắc mọi lệnh ghi vào bảng đều phải tuân theo, kể cả script nhập liệu.

### Đọc từng dòng DDL

```sql
CREATE TEMP TABLE ticket_example (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    booking_id int NOT NULL REFERENCES booking(id),
    seat_code text NOT NULL,
    price numeric(15,2) NOT NULL CHECK (price >= 0),
    UNIQUE (booking_id, seat_code)
);
```

- IDENTITY sinh số. PRIMARY KEY kiểm tra số đó duy nhất và có giá trị. Một bảng có thể có nhiều khóa ứng viên, ta chọn một làm khóa chính.
- REFERENCES từ chối booking_id không tìm thấy. Nếu bỏ NOT NULL, giá trị NULL có thể đi qua FK đơn cột.
- CHECK chấp nhận giá 0 để hỗ trợ vé tặng. Muốn cấm vé tặng thì dùng > 0. Quy tắc này cần thống nhất với nghiệp vụ.
- UNIQUE kiểm tra **cả cặp**. Hai dòng (1,A1) và (1,A2) hợp lệ vì chúng khác nhau ở cột thứ hai.

### Điều xảy ra khi xóa cha

Với NO ACTION mặc định, DB kiểm tra quan hệ tham chiếu và có thể từ chối xóa cha còn con. CASCADE xóa theo, SET NULL giữ con nhưng bỏ liên kết nếu cột cho phép. Hãy thử nghĩ về vé đã bán cần lưu để đối soát trước khi chọn CASCADE. Khi xử lý lỗi trong Java, mã PostgreSQL 23505 biểu thị trùng khóa duy nhất, 23503 là lỗi FK. Kiểm tra tên constraint trước khi chuyển lỗi thành thông báo “ghế đã bán”.

## Thực hành

```sql
SELECT booking_id,seat_code,count(*) FROM booking_seat GROUP BY booking_id,seat_code HAVING count(*)>1;
```

Hai đơn khác nhau cùng chứa A1 có vi phạm không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Không vi phạm UNIQUE(booking_id,seat_code). Trong [migration](../booking-service/src/main/resources/db/migration/V1__init.sql), sold_seat dùng UNIQUE(showtime_id,seat_code) để chặn bán trùng. Hai cột đều NOT NULL, tránh trường hợp UNIQUE mặc định cho nhiều NULL.

</details>

[Mục lục](README.md) · [Bài tiếp theo](03-chuan-hoa-va-du-lieu-lich-su.md)
