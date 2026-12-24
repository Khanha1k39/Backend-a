# 5. Từ lúc ghi một document đến lúc tìm thấy nó

## Phân biệt node, shard và replica

Một node là một tiến trình Elasticsearch. Cluster là nhóm node phối hợp. Mỗi primary shard là một phần dữ liệu, bên trong là một Lucene index. Replica shard là bản sao của một primary, có thể phục vụ đọc và được thăng cấp khi cần. Hai primary, mỗi primary có một replica, tạo thành bốn bản shard cần phân bổ.

Khi ghi theo ID, ES dùng routing, mặc định dựa trên ID, để xác định shard phụ trách. Khi tìm không giới hạn routing, node nhận request điều phối việc hỏi một bản của mỗi shard liên quan. Mỗi shard trả danh sách ứng viên tốt nhất, node điều phối trộn kết quả và lấy nội dung của các tài liệu được chọn. Hai pha này thường được gọi là query và fetch.

## Thử nhìn cụm một máy

```powershell
Invoke-EsLab GET '_cat/shards/lab-films-v1?format=json'
Invoke-EsLab PUT 'lab-films-v1/_settings' '{"index":{"number_of_replicas":1}}'
Invoke-EsLab GET '_cluster/health/lab-films-v1'
Invoke-EsLab PUT 'lab-films-v1/_settings' '{"index":{"number_of_replicas":0}}'
```

Với một node, replica của cùng shard không được đặt cạnh primary trên cùng máy. Sau khi yêu cầu thêm replica, đợi cụm cập nhật trạng thái. Yellow nghĩa là mọi primary đã được phân bổ nhưng còn replica thiếu. Red nghĩa là ít nhất một primary chưa được phân bổ. Green nghĩa là các bản được yêu cầu đều đã phân bổ. Index một primary, zero replica có thể green dù vẫn chỉ có một bản dữ liệu.

## Refresh, flush, merge

Hãy tưởng tượng tài liệu vừa được giữ trong bộ đệm để lập chỉ mục và ghi thông tin phục hồi vào translog. Refresh làm các segment mới có thể được searcher nhìn thấy. Flush thực hiện Lucene commit và bắt đầu thế hệ translog mới. Merge gộp segment nhỏ, thu hồi dần dữ liệu cũ bị đánh dấu xóa. Ba thao tác phục vụ ba mục tiêu riêng.

```powershell
Invoke-EsLab PUT 'lab-films-v1/_settings' '{"index":{"refresh_interval":"-1"}}'
Invoke-EsLab POST 'lab-films-v1/_refresh'
Invoke-EsLab POST 'lab-films-v1/_update/42' '{"doc":{"title":"Green Galaxy","version":2}}'
Invoke-EsLab GET 'lab-films-v1/_doc/42'
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"match":{"title":"green"}}}'
Invoke-EsLab POST 'lab-films-v1/_refresh'
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"match":{"title":"green"}}}'
Invoke-EsLab PUT 'lab-films-v1/_settings' '{"index":{"refresh_interval":"1s"}}'
```

GET realtime dự kiến thấy Green Galaxy. Search đầu có thể chưa thấy, sau refresh tìm được 42. Kể cả khi có refresh khác xen vào làm kết quả đầu đã thấy, hãy kiểm tra cài đặt cuối để các bài sau hoạt động. refresh=wait_for đợi một lần refresh làm thay đổi nhìn thấy được. Nếu tắt refresh tự động rồi dùng wait_for, request có thể phải chờ tới khi có lần refresh khác.

## Tại sao phân trang sâu đắt?

Trang từ vị trí 9000 lấy 20 dòng có thể buộc mỗi shard giữ 9020 ứng viên hàng đầu. Trên 5 shard, có thể phải xét tới 45100 ứng viên trước khi trả 20. Với tập thay đổi, dùng point in time (PIT) để cố định góc nhìn và search_after để lấy tiếp sau giá trị sort cuối.

```powershell
$pit = (Invoke-EsLab POST 'lab-films-v1/_pit?keep_alive=1m' | ConvertFrom-Json).id
$body = @{size=2;pit=@{id=$pit;keep_alive='1m'};sort=@(@{rating='desc'},@{_shard_doc='asc'})}
$first = Invoke-EsLab POST '_search' ($body | ConvertTo-Json -Depth 8) | ConvertFrom-Json
$first.hits.hits._id
if ($first.pit_id) { $body.pit.id = $first.pit_id }
$body['search_after'] = $first.hits.hits[-1].sort
$second = Invoke-EsLab POST '_search' ($body | ConvertTo-Json -Depth 8) | ConvertFrom-Json
$second.hits.hits._id
if ($second.pit_id) { $body.pit.id = $second.pit_id }
Invoke-EsLab DELETE '_pit' (@{id=$body.pit.id} | ConvertTo-Json)
```

Kỳ vọng 44,42 rồi 43. DELETE cuối đóng riêng tài nguyên PIT của lab. Dùng cùng query và sort giữa hai trang, lấy đầy đủ mảng sort. Một PIT mở lâu có thể giữ lại segment cũ nên cần quản lý thời hạn.

[Bài 6 · Đồng bộ và alias](06-sync.md)
