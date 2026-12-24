# 14. Chọn loại index và tìm kiếm

**B-tree có giúp tìm chuỗi chứa từ khóa?**

B-tree hợp với bằng, khoảng và sắp xếp. Với LIKE 'an%' khả năng dùng phụ thuộc collation và operator class. LIKE '%an%' thiếu tiền tố cố định. GIN với pg_trgm có thể lọc ứng viên cho chuỗi con đủ dài. GIN cũng có operator class cho JSONB. BRIN lưu thống kê theo vùng trang, hợp bảng log lớn ghi gần theo thời gian.

## Lựa chọn theo toán tử

Một index hỗ trợ một nhóm phép toán thông qua operator class. Đọc yêu cầu “tìm phim” vẫn chưa đủ. Tìm đúng mã, tìm chuỗi giữa tiêu đề và tìm theo từ trong mô tả dẫn đến ba cách tổ chức dữ liệu khác nhau.

### Thử tìm tên phim

- Tra mã chính xác dùng phép bằng. B-tree còn hỗ trợ thứ tự, Hash index chỉ phục vụ phép bằng.
- Tìm chuỗi nằm giữa tên có thể dùng trigram. Từ cinema sinh ra các mảnh như cin, ine, nem, ema. Nếu từ khóa là ine, index giúp chọn ứng viên rồi hệ thống kiểm lại điều kiện. Mẫu quá ngắn có thể thiếu mảnh chọn lọc.
- Tìm văn bản theo từ dùng tsvector và tsquery. Bộ phân tích quyết định chuẩn hóa từ. Kiểm thử tên tiếng Việt có dấu và không dấu trên chính cấu hình đã chọn.


### GIN và BRIN lưu thông tin gì?

GIN giống mục tra cứu ở cuối sách. Một thành phần trỏ đến danh sách bản ghi chứa nó. Một tài liệu dài có nhiều thành phần nên thêm một dòng có thể phát sinh nhiều cập nhật. BRIN có thể chỉ lưu min và max của thời gian cho từng vùng trang. Nếu vùng thứ nhất chỉ chứa tháng 1 thì truy vấn tháng 3 bỏ qua được cả vùng. Nếu mỗi vùng đều lẫn cả năm, hiệu quả giảm mạnh.

Để tự kiểm tra, hãy so sánh cùng số lượng dòng log được nhập theo thời gian với log được nhập ngẫu nhiên. Giải thích vì sao cùng một câu lọc ngày cho số trang cần kiểm tra khác nhau.

## Thực hành

```sql
EXPLAIN SELECT id FROM booking WHERE lower(user_id)='an';
```

Vì sao lab_history không trực tiếp tra theo lower?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Khóa trong index là user_id gốc. Nếu thường xuyên lọc như vậy, thử CREATE INDEX lab_lower ON booking(lower(user_id)) rồi đo trên dữ liệu đủ lớn. Với mã người dùng phân biệt hoa thường, cần xác nhận nghiệp vụ trước khi đổi phép so sánh.

</details>

[Mục lục](README.md) · [Bài tiếp theo](15-explain-analyze-va-toi-uu-sql.md)
