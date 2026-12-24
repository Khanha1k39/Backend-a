# 24. Mapping quan hệ và cascade

**Xóa đơn có xóa mọi dữ liệu con không?**

Trong mapping hai chiều OneToMany và ManyToOne thông thường, phía giữ FK sở hữu quan hệ, mappedBy trỏ đến thuộc tính bên sở hữu. Cập nhật cả hai phía để object và SQL nhất quán. Cascade PERSIST truyền thao tác lưu. orphanRemoval xóa con khi bị gỡ khỏi quan hệ do cha quản lý.

## Hai chiều trong Java, một khóa ngoại trong SQL

Trong bộ nhớ, cha có List các ghế và ghế có thể giữ tham chiếu ngược về cha. Ở DB chỉ có một booking_id. JPA cần biết phía nào quyết định giá trị FK khi đồng bộ hai biểu diễn.

### Mẫu mapping minh họa

```java
// Trong Booking
@OneToMany(mappedBy = "booking", cascade = CascadeType.PERSIST,
           orphanRemoval = true)
private List<BookingSeat> seats = new ArrayList<>();

public void addSeat(BookingSeat seat) {
    seats.add(seat);
    seat.setBooking(this);
}

// Trong BookingSeat
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "booking_id", nullable = false)
private Booking booking;
```

Giả sử chỉ chạy seats.add(seat). Khi debug thấy danh sách cha có ghế nhưng seat.getBooking() vẫn trống. Khi persist truyền xuống con, ORM có thể báo quan hệ bắt buộc bị thiếu. Nếu chỉ gọi setBooking, phía ghi FK đã được cập nhật nhưng DTO dựng từ danh sách cũ có thể thiếu ghế. Hàm addSeat gom hai thao tác để chúng luôn đi cùng nhau.

### Hai câu hỏi khác nhau về vòng đời

Cascade quyết định thao tác trên cha có tiếp tục đến con không. Fetch quyết định dữ liệu liên quan được tải khi nào. Một quan hệ có thể vừa LAZY vừa cascade PERSIST. Hãy tách hai trục này khi review annotation.

Ví dụ xóa một ghế khỏi đơn đang soạn. orphanRemoval phù hợp nếu dòng ghế không còn ý nghĩa riêng khi tách khỏi đơn. Còn ghế vật lý trong sơ đồ phòng vẫn tồn tại sau khi hủy đơn. Mapping từ đơn đến ghế vật lý cần tôn trọng vòng đời đó.

## Thực hành

```sql
SELECT conname,pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid='booking_seat'::regclass;
```

Xóa bằng SQL trực tiếp có chạy CascadeType.REMOVE không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Không. DB áp dụng FK. Lab không khai báo ON DELETE CASCADE. Dự án thật booking_seat có ON DELETE CASCADE, sold_seat tham chiếu booking không có cascade nên có thể chặn xóa đơn đã bán. Cẩn thận khi cascade REMOVE với dữ liệu nhiều cha dùng chung.

</details>

[Mục lục](README.md) · [Bài tiếp theo](25-n-cong-mot-va-fetch-plan.md)
