# 13. Index ghép và index một phần

**Chọn thứ tự cột bằng cách nào?**

Với (user_id,created_at DESC), các đơn cùng người nằm cạnh nhau theo thời gian. Lọc bằng user_id rồi lấy 10 đơn mới nhất có thể dừng sớm. Chỉ lọc thời gian trên mọi người khó thu hẹp cùng một dải. Planner vẫn có thể dùng index tùy chi phí.

## Sắp khóa giống cách sắp danh bạ

Hãy sắp các dòng theo người, rồi trong mỗi người theo thời gian mới nhất trước. Kết quả có dạng An ngày 2, An ngày 1, Bình ngày 2, Chi ngày 3. Muốn xem mọi đơn ngày 2 phải đi qua nhiều nhóm. Muốn lấy đơn mới nhất của An chỉ cần tìm đầu nhóm An.

### Ba yêu cầu, cùng một index

| Điều kiện với (user_id, created_at DESC) | Cách suy luận |
|---|---|
| user_id = an | Các dòng cần tìm liền nhau |
| user_id = an và created_at từ ngày 2 | Thu hẹp tiếp ngay trong nhóm An |
| ORDER BY created_at DESC trên toàn hệ thống | Thời gian bắt đầu lại ở mỗi người nên không có thứ tự toàn cục mong muốn |

Thứ tự khóa thường xuất phát từ điều kiện bằng, khoảng cần đọc và thứ tự cần phục vụ. Câu “luôn đặt cột phân biệt cao nhất trước” bỏ qua việc API thường lọc theo cột nào.

### Khi index chỉ chứa một phần bảng

Hãy hình dung 10 triệu đơn nhưng chỉ 500 đang chờ. Job hết hạn chỉ cần 500 ứng viên. Điều kiện WHERE trên CREATE INDEX là tiêu chuẩn thành viên. Khi đơn đổi từ PENDING sang CONFIRMED, phiên bản mới không thuộc tập này. Chi phí duy trì vẫn tồn tại khi dòng đi vào hoặc rời tập.

### Trước khi bỏ một index

UNIQUE(booking_id,seat_code) đã có khả năng tìm theo booking_id. Một index riêng trên booking_id có thể nhỏ hơn. So sánh kích thước, lượt sử dụng trong cả chu kỳ báo cáo và plan trước khi kết luận dư thừa.

## Thực hành

```sql
CREATE INDEX lab_pending ON booking(created_at) WHERE status='PENDING';
EXPLAIN SELECT id FROM booking WHERE status='PENDING' ORDER BY created_at LIMIT 10;
```

Vì sao index nhỏ này không phục vụ truy vấn mọi trạng thái?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Nó chỉ chứa PENDING. Planner phải chứng minh điều kiện truy vấn kéo theo điều kiện index. Generic plan với status là tham số có thể thiếu thông tin đó. So với idx_booking_status_expires trong migration thật dùng expires_at để quét đơn quá hạn. Chạy CREATE một lần mỗi phiên.

</details>

[Mục lục](README.md) · [Bài tiếp theo](14-chon-loai-index-va-tim-kiem.md)
