# 6. Từ PostgreSQL sang Elasticsearch

## Đọc đường đi trong movie-service

GET /api/movies/search?q=galaxy vào MovieService.search. Nếu từ khóa chỉ có khoảng trắng, service dùng danh sách trang đầu kích thước 20. Nếu có từ khóa, nó trim rồi dùng adapter khi được cấu hình. ElasticsearchMovieSearchAdapter dựng NativeQuery, lấy tối đa 50 hit từ trang 0 và chuyển thành DTO. Khi adapter vắng hoặc ném exception, code đi xuống movieRepository.searchByKeyword dùng LOWER và LIKE chứa chuỗi.

Hãy tự tìm các mốc này bằng lệnh bên dưới.

```powershell
rg -n 'isBlank|searchAdapter|searchByKeyword' movie-service/src/main/java -g MovieService.java
rg -n 'multiMatch|fields|fuzziness|PageRequest' movie-service/src/main/java -g ElasticsearchMovieSearchAdapter.java
rg -n 'ApplicationReadyEvent|AFTER_COMMIT|findAll|catch' movie-service/src/main/java -g MovieIndexSyncListener.java
```

### Phân biệt ba kết quả

| ES trả về | App thực hiện | Điều có thể xảy ra |
|---|---|---|
| Exception | Truy vấn PostgreSQL | galaxi không khớp galaxy với phép tìm chuỗi thường |
| 200, hits rỗng | Trả danh sách rỗng | Một phim có thật nhưng chưa đồng bộ |
| Có hit với version 1 | Trả hit hiện có | DB có thể đã ở version 2 |

Nếu ES chỉ thiếu một phần dữ liệu, fallback trên exception sẽ không phát hiện. Tự động truy vấn DB với mọi kết quả rỗng cũng tốn kém vì từ khóa thực sự không khớp rất phổ biến. Theo dõi chênh lệch version và bổ sung công việc đối soát độc lập.

## AFTER_COMMIT còn hở khoảng nào?

Listener nhận UPSERT hoặc DELETE sau khi transaction DB commit nên tránh ghi kết quả của giao dịch rollback. Nếu tiến trình chết sau commit trước khi thực thi listener, sự kiện trong bộ nhớ có thể mất. Trong dự án, lỗi đồng bộ được bắt và ghi cảnh báo. Khi khởi động, code tìm tất cả rồi saveAll. Việc ghi lại danh sách hiện tại không tự loại phim đã bị xóa khỏi DB khi ES gặp lỗi. Với bảng lớn, findAll còn có thể tạo áp lực heap.

Giải pháp nâng cao là ghi outbox trong transaction lưu phim. Worker gửi lại được, dùng id phim ổn định và kiểm tra phiên bản. Version trong _source đơn thuần chỉ là một thuộc tính. Muốn tránh sự kiện v1 ghi đè v2, đường ghi phải thực sự xét version, ví dụ external versioning với nguồn số tăng nhất quán. Với delete muộn cần giữ dấu xóa hoặc mốc version đủ lâu để bản cũ không được tạo trở lại.

## Lab thay mapping bằng alias

Một alias là tên truy vấn có thể trỏ tới index vật lý khác nhau theo thời gian. Bài này dùng alias lab-catalog mới. Điều kiện đầu vào là ba phim của bài 1. Dừng ghi dữ liệu mẫu trong thời gian sao chép. Kiểm tra số bản ghi trước khi chạy lệnh chuyển cuối.

```powershell
Invoke-EsLab POST '_aliases' '{"actions":[{"add":{"index":"lab-films-v1","alias":"lab-catalog"}}]}'
Invoke-EsLab PUT 'lab-films-v2' '{"settings":{"number_of_shards":1,"number_of_replicas":0,"analysis":{"analyzer":{"folding":{"type":"custom","tokenizer":"standard","filter":["lowercase","asciifolding"]}}}},"mappings":{"properties":{"title":{"type":"text","fields":{"raw":{"type":"keyword"},"folded":{"type":"text","analyzer":"folding"}}},"genres":{"type":"keyword"},"status":{"type":"keyword"},"director":{"type":"text"},"description":{"type":"text"},"rating":{"type":"double"},"released":{"type":"date"},"version":{"type":"long"}}}}'
Invoke-EsLab POST '_reindex?refresh=true' '{"source":{"index":"lab-films-v1"},"dest":{"index":"lab-films-v2"}}'
Invoke-EsLab GET 'lab-films-v2/_count'
Invoke-EsLab POST 'lab-films-v2/_analyze' '{"field":"title.folded","text":"Mùa Hè"}'
```

Kỳ vọng failures trống, count 3 và token mua, he. Kiểm tra thêm id và version. Khi đã thấy đúng kết quả, đổi alias trong một request.

```powershell
Invoke-EsLab POST '_aliases' '{"actions":[{"remove":{"index":"lab-films-v1","alias":"lab-catalog"}},{"add":{"index":"lab-films-v2","alias":"lab-catalog"}}]}'
Invoke-EsLab GET '_alias/lab-catalog'
```

Kết quả phải chỉ còn v2 trỏ tới alias. V1 vẫn giữ nguyên. Để luyện rollback khi chưa có ghi mới, đảo v1 và v2 trong lệnh đổi alias. Dự án hiện dùng index movies cố định. Lab mô tả cách chuyển đổi cho ứng dụng đã cấu hình đọc qua alias.

### Nếu vẫn có người sửa phim trong lúc reindex

Ghi lại mốc thay đổi trước khi copy, lưu liên tục các thay đổi kể cả xóa. Sau khi copy, phát bù theo thứ tự phiên bản, so sánh độ trễ và nội dung mẫu. Khi chuyển đích, bảo đảm đường ghi mới cũng chuyển hoặc vẫn được phát bù. Nếu muốn rollback cần giữ bản cũ bắt kịp các thay đổi sau chuyển. Số lượng tài liệu bằng nhau không loại được trường hợp một phim thừa và một phim thiếu.

[Bài 7 · Thi thử](07-thi.md)
