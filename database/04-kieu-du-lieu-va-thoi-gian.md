# 4. Kiểu dữ liệu và thời gian

**Vì sao tiền dùng BigDecimal?**

NUMERIC(15,2) giữ tối đa 13 chữ số phần nguyên và 2 chữ số thập phân. float lưu xấp xỉ nhị phân. Trong Java tạo BigDecimal từ chuỗi và quy định cách làm tròn. TIMESTAMPTZ biểu diễn thời điểm, hiển thị theo múi giờ phiên, không giữ tên vùng ban đầu. UUID hữu ích khi nhiều nơi tự tạo ID, lớn hơn BIGINT.

## Một giá trị đi từ Java xuống PostgreSQL

Kiểu dữ liệu quyết định phép toán, miền hợp lệ và cách so sánh. VARCHAR lưu được chuỗi “100000” nhưng sắp theo văn bản có thể xếp “9” sau “100000”. Chọn kiểu theo phép toán sẽ thực hiện.

### Ba quyết định khi lưu tiền

Chọn đơn vị, số lẻ cho phép và thời điểm làm tròn. Ví dụ chia 100000 cho 3 rồi làm tròn mỗi phần thành 33333 sẽ thiếu 1 đồng. Một quy tắc có thể là chia hai phần 33333 và phân phần dư vào dòng cuối. Trong Java, BigDecimal.divide với phép chia vô hạn cần scale và RoundingMode phù hợp. compareTo coi 2.0 và 2.00 bằng nhau về số, equals còn xét scale. Điều này ảnh hưởng khi dùng làm khóa HashMap.

### Một thời điểm có hai cách hiển thị

```sql
SELECT timestamptz '2026-01-02 00:30+07' AT TIME ZONE 'UTC' AS utc_time,
       timestamptz '2026-01-02 00:30+07' AT TIME ZONE 'Asia/Ho_Chi_Minh' AS vn_time;
```

Kết quả là 17:30 ngày 1 ở UTC và 00:30 ngày 2 tại Việt Nam. Nếu gom doanh thu theo ngày UTC, đơn này bị đưa sang ngày trước so với báo cáo của rạp. Ở Java, Instant phù hợp mốc thanh toán, LocalDate phù hợp ngày sinh. Với lịch lặp 9 giờ sáng tại từng rạp, giữ cả giờ địa phương và ZoneId để xác định đúng thời điểm cho từng ngày.

## Thực hành

```sql
SELECT id,created_at AT TIME ZONE 'Asia/Ho_Chi_Minh' AS local_time FROM booking ORDER BY id;
```

Lọc đơn ngày 2 tháng 1 giờ Việt Nam thế nào?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Dùng created_at >= '2026-01-02 00:00+07' AND created_at < '2026-01-03 00:00+07'. Kết quả 2 và 3. Khoảng nửa mở tránh đếm hai lần lúc nửa đêm và cho phép dùng index thời gian thông thường.

</details>

[Mục lục](README.md) · [Bài tiếp theo](05-select-va-null.md)
