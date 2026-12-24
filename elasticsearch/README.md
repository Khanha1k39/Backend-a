# Elasticsearch từ một ô tìm kiếm đến hệ thống nhiều máy

Người dùng gõ “galaxi” và muốn thấy “Galaxy”. Quản trị viên đổi tên phim và muốn kiểm tra kết quả ngay. Hai việc này đòi hỏi hai kiến thức khác nhau là **độ liên quan** và **độ mới của dữ liệu**. Bạn sẽ tự đo cả hai bằng ba bộ phim giả lập.

## Mở môi trường học

Dùng PowerShell, Docker Desktop chạy Linux containers, dành đủ bộ nhớ cho Elasticsearch. Các bài dùng Elasticsearch 8.15.3 giống Compose của dự án. Cổng 19200 chỉ mở trên máy học. Xác thực được tắt riêng cho container lab này. Không chạy lab trên index movies của dự án.

```powershell
docker run -d --name cinema-es-lab -p 127.0.0.1:19200:9200 -e "discovery.type=single-node" -e "xpack.security.enabled=false" -e "ES_JAVA_OPTS=-Xms512m -Xmx512m" docker.elastic.co/elasticsearch/elasticsearch:8.15.3
docker logs --tail 15 cinema-es-lab
```

Đợi node khởi động. Trong cùng cửa sổ PowerShell, khai báo hàm dưới đây. Mở cửa sổ khác thì khai báo lại. Nếu container đã dừng, dùng docker start cinema-es-lab. Hàm nhận phương thức HTTP, đường dẫn và nội dung JSON. Chuỗi JSON dùng dấu nháy đơn bên ngoài để PowerShell giữ nguyên dấu ngoặc kép bên trong.

```powershell
function Invoke-EsLab {
    param([string]$Verb, [string]$Path, [string]$Payload)
    $request = @{
        Method = $Verb
        Uri = "http://127.0.0.1:19200/$Path"
        TimeoutSec = 30
    }
    if ($Payload) {
        $request.ContentType = 'application/json; charset=utf-8'
        $request.Body = [Text.Encoding]::UTF8.GetBytes($Payload)
    }
    Invoke-RestMethod @request | ConvertTo-Json -Depth 30
}
Invoke-EsLab GET '_cluster/health'
```

Nếu báo connection refused, kiểm tra docker logs và chờ node nhận HTTP rồi thử lại. Nếu thấy tên cluster và number_of_nodes bằng 1 thì đã sẵn sàng. Chọn tên index lab mới nếu đã có dữ liệu của lần trước, thay đồng nhất trong các bài.

## Lộ trình 7 buổi

1. [Tạo index, mapping và dữ liệu](01-index.md). Làm đầu tiên vì các bài sau dùng lại dữ liệu.
2. [Analyzer, inverted index và tiếng Việt](02-analyzer.md). Nhìn thấy các token được lưu.
3. [Query DSL và filter](03-query.md). Dự đoán chính xác ID trả về.
4. [BM25, boost, fuzzy và đánh giá chất lượng](04-ranking.md). Giải thích một kết quả đứng đầu.
5. [Lucene, shard, refresh và phân trang](05-shard.md). Đọc phản hồi từ hệ thống nhiều máy.
6. [Đồng bộ Spring, đổi mapping và alias](06-sync.md). Thực hành chuyển index.
7. [Sự cố, thi thử và bài tổng hợp](07-thi.md). Kết hợp PostgreSQL, Redis và ES.

Mỗi buổi hãy lưu ba thứ vào ghi chú cá nhân gồm lệnh đã chạy, kết quả quan sát và giải thích của bạn. Có thể dừng container học bằng docker stop cinema-es-lab sau buổi học.
