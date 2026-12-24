# 15. EXPLAIN ANALYZE và tối ưu SQL

**API lịch sử mất 5 giây, bắt đầu ở đâu?**

Đo riêng thời gian chờ connection, thời gian SQL và số query. Đọc plan từ các nút con. cost là đơn vị ước tính. actual rows và actual time là trung bình mỗi vòng, nhân loops để ước lượng khối lượng. Thời gian nút cha đã gồm con. shared read có thể được cache hệ điều hành phục vụ.

## Đọc một execution plan từ dưới lên

SQL mô tả kết quả mong muốn. Planner cân nhắc nhiều cách lấy kết quả, dùng thống kê và tham số chi phí để chọn. Executor chạy các nút, nút con cung cấp dòng cho nút cha. LIMIT có thể dừng xin dòng sớm, còn Sort thông thường phải xem toàn bộ đầu vào để biết dòng nào đứng đầu.

### Giải mã một dòng minh họa

```text
Index Scan using lab_history on booking
  (cost=0.29..52.10 rows=10 width=48)
  (actual time=0.020..0.080 rows=40 loops=25)
```

- 0.29 là chi phí dự đoán trước dòng đầu. 52.10 là chi phí dự đoán khi lấy hết. width là kích thước trung bình ước lượng theo byte của một dòng đầu ra.
- 10 so với 40 nghĩa là mỗi lượt trả trung bình gấp bốn lần dự báo. 25 lượt tương đương khoảng 1000 dòng được phát ra từ nút này.
- 0.080 ms nhân 25 cho khoảng 2 ms thực thi cộng dồn tại nút. Không cộng lại toàn bộ nút cha và con vì sẽ đếm thời gian lặp.

### Theo dấu một truy vấn chậm

Nếu Rows Removed by Filter lớn, tìm điều kiện nào chỉ được áp dụng sau khi đọc. Nếu Index Cond đã lọc tốt nhưng API vẫn chậm, xem lượng dữ liệu trả về và thời gian chuyển thành DTO. Nếu ước lượng sai ngay dưới đáy cây, lỗi có thể lan lên làm planner chọn sai cách JOIN. Thử ANALYZE sau một đợt nhập lớn rồi so sánh lại cùng truy vấn.

## Thực hành

```sql
CREATE TEMP TABLE perf AS SELECT n AS id,n%1000 AS uid FROM generate_series(1,100000) n;
ANALYZE perf;
EXPLAIN (ANALYZE,BUFFERS) SELECT * FROM perf WHERE uid=7;
CREATE INDEX perf_uid ON perf(uid);
ANALYZE perf;
EXPLAIN (ANALYZE,BUFFERS) SELECT * FROM perf WHERE uid=7;
```

Ghi lại số dòng, scan, buffers và thời gian. Có gì cần giữ cố định?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Cả hai trả 100 dòng. So cùng dữ liệu và tham số, chạy lặp để giảm ảnh hưởng cache. Nếu ước lượng sai xa, kiểm tra thống kê và phân bố lệch. Nếu sort tràn đĩa, xem Sort Method và temp. ANALYZE thực thi câu lệnh nên chỉ thử ghi trong môi trường lab.

</details>

[Mục lục](README.md) · [Bài tiếp theo](16-thuat-toan-join.md)
