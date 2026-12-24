# 16. Thuật toán JOIN

**Tại sao cùng câu JOIN nhưng plan thay đổi?**

Nested Loop duyệt từng dòng ngoài rồi tra bên trong, hợp khi ít dòng ngoài và có index tra nhanh. Hash Join dựng bảng băm cho một đầu vào rồi dò bằng khóa bằng nhau. Merge Join đi dọc hai nguồn đã sắp theo khóa. Chi phí sort và bộ nhớ ảnh hưởng lựa chọn.

## Tính chi phí bằng ví dụ nhỏ

Giả sử có 10000 đơn và 30000 ghế. API thứ nhất mở đúng một đơn, API thứ hai xuất toàn bộ ghế để đối soát. Cả hai đều nối theo booking_id nhưng số lần tra cứu rất khác.

### Nested Loop

Đặt đơn ở phía ngoài. Với mỗi đơn, tìm tất cả ghế tương ứng ở phía trong. Nếu có một đơn và index phù hợp, ta chỉ cần một lần dò. Nếu mỗi lần đều duyệt đủ 30000 ghế cho 10000 đơn thì có thể phải xét 300 triệu cặp. Đó là lý do loops cần đọc cùng actual rows.

### Hash Join

Giả sử DB dựng bảng băm từ 10000 đơn, khóa là id. Khi đọc ghế A1 có booking_id = 1, nó tra nhóm băm của 1 và kiểm tra lại khóa. Các dòng khác nhau có thể cùng nhóm băm. Nếu bảng băm không vừa bộ nhớ, DB có thể ghi tạm các lô để xử lý tiếp.

### Merge Join

Hai dãy khóa đã sắp là [1,2,3,4] và [1,1,2,3]. Khi hai đầu cùng bằng 1, phát cả hai cặp của đơn 1. Đến đơn 4 danh sách ghế đã hết. Nếu không có thứ tự sẵn thì cần tính thêm chi phí sắp xếp. Thử thêm WHERE b.id = 1 vào bài dưới và kiểm tra cả số dòng thực tế lẫn cách nối.

## Thực hành

```sql
EXPLAIN (ANALYZE,BUFFERS) SELECT b.id,s.price FROM booking b JOIN booking_seat s ON s.booking_id=b.id;
```

Nếu phía ngoài 10000 dòng, phía trong Seq Scan loops=10000 thì sao?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Kiểm tra số dòng đọc mỗi vòng, index booking_id và độ chính xác ước lượng. Nếu cần gần hết hai bảng, quét một lần rồi hash có thể rẻ hơn. Hash Batches lớn hơn 1 gợi ý chia lô, kiểm tra temp I/O trước khi đổi work_mem.

</details>

[Mục lục](README.md) · [Bài tiếp theo](17-acid-va-ranh-gioi-transaction.md)
