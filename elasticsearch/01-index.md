# 1. Tại sao một hệ thống phim có thêm Elasticsearch?

## Ba câu hỏi khác nhau về cùng bộ phim

“Phim 42 có tồn tại không?” phù hợp tra khóa chính. “Cho tôi xem lại chi tiết phim 42” có thể tận dụng cache theo id. “Tôi chỉ nhớ tên phim có chữ galaxy và đạo diễn tên An” cần tìm ứng viên và xếp hạng. Elasticsearch chuyên tổ chức dữ liệu để tìm kiếm theo trường, từ và mức liên quan. Với danh mục nhỏ, một truy vấn PostgreSQL được tối ưu vẫn có thể đủ, tránh chi phí đồng bộ thêm một bản sao.

## Đọc một địa chỉ HTTP

Trong PUT /lab-films-v1/_doc/42, PUT yêu cầu ghi tại địa chỉ xác định. lab-films-v1 là index, một tập document có cấu hình chung. _doc/42 chỉ định tài liệu có mã 42. Mỗi document là một đối tượng JSON. Mapping mô tả mỗi trường sẽ được lập chỉ mục theo kiểu nào. _source thông thường lưu nội dung JSON để đọc lại. Những cấu trúc phục vụ tìm kiếm có thể khác hoàn toàn hình dạng JSON đó.

### Chọn kiểu trước khi đưa dữ liệu vào

| Field | Kiểu | Lý do |
|---|---|---|
| title | text và trường phụ raw kiểu keyword | Tìm theo từ và sắp tên chính xác |
| genres | keyword nhiều giá trị | Đếm phim theo từng nhãn |
| status | keyword | Lọc đúng mã |
| rating | double | So với ngưỡng |
| released | date | Lọc theo ngày và sắp thời gian |
| version | long | Theo dõi phiên bản nghiệp vụ |

Một field có thể chứa mảng các giá trị cùng kiểu. Với mảng object, nếu cần ghép đúng thuộc tính trong cùng một phần tử thì cân nhắc nested. Ví dụ diễn viên An đóng vai bác sĩ, Bình đóng vai cảnh sát. Mảng object thông thường có thể trở thành hai tập tên và vai riêng biệt. Truy vấn An và cảnh sát khi ấy có thể khớp sai. Nested giữ được quan hệ trong từng phần tử và tăng chi phí lưu, truy vấn.

## Tạo index và ba phim

Đã mở môi trường và khai báo Invoke-EsLab ở mục lục. Mỗi dòng là một request. Trên phiên mới, tạo index trả acknowledged true, ba lần ghi trả result created.

```powershell
Invoke-EsLab PUT 'lab-films-v1' '{"settings":{"number_of_shards":1,"number_of_replicas":0},"mappings":{"dynamic":"strict","properties":{"title":{"type":"text","fields":{"raw":{"type":"keyword"}}},"description":{"type":"text"},"director":{"type":"text"},"genres":{"type":"keyword"},"status":{"type":"keyword"},"rating":{"type":"double"},"released":{"type":"date"},"version":{"type":"long"}}}}'
Invoke-EsLab PUT 'lab-films-v1/_doc/42' '{"title":"Blue Galaxy","description":"A voyage beyond Earth","director":"An","genres":["Sci-Fi","Adventure"],"status":"OPEN","rating":8.5,"released":"2026-01-01","version":1}'
Invoke-EsLab PUT 'lab-films-v1/_doc/43' '{"title":"Blue River","description":"A galaxy in the sky","director":"Binh","genres":["Drama"],"status":"OPEN","rating":7.2,"released":"2026-02-01","version":1}'
Invoke-EsLab PUT 'lab-films-v1/_doc/44?refresh=wait_for' '{"title":"Galaxy Night","description":"A night in space","director":"An","genres":["Sci-Fi"],"status":"UPCOMING","rating":9,"released":"2026-03-01","version":1}'
Invoke-EsLab GET 'lab-films-v1/_count'
Invoke-EsLab GET 'lab-films-v1/_doc/42'
```

Cả ba ghi vào cùng shard. Sau lần chờ refresh cuối kỳ vọng count bằng 3. Trong GET tìm _id, _version và _source.version. _version được Elasticsearch quản lý, version trong _source do ứng dụng cung cấp. Gửi lại cùng PUT cho cùng ID có thể tăng _version trong khi version nghiệp vụ giữ nguyên.

## Thử một lỗi mapping

```powershell
Invoke-EsLab PUT 'lab-films-v1/_doc/45' '{"title":"Other","unknownPrice":42}'
```

Vì dynamic strict, field chưa khai báo làm yêu cầu bị từ chối với HTTP 400. Chạy lại _count vẫn có 3 phim. Nếu cho phép dynamic mapping, giá trị đầu tiên có thể dẫn đến kiểu không mong muốn. Ví dụ mã 0012 cần giữ số 0 ở đầu, hãy mô hình hóa dạng keyword và gửi chuỗi.

**Tự trả lời.** Khi client gửi PUT chỉ có title cho ID đã có, điều gì xảy ra? PUT _doc thay thế nội dung document. Nếu cần sửa riêng một phần, dùng POST _update với doc chứa trường cần thay. Ở bên trong Lucene, ngay cả việc sửa một trường vẫn có thể yêu cầu lập chỉ mục lại tài liệu.

[Bài 2 · Phân tích văn bản](02-analyzer.md)
