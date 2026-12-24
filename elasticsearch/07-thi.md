# 7. Phỏng vấn thử Elasticsearch và bài tích hợp

## 15 phút đọc log hệ thống

```powershell
Invoke-EsLab GET '_cluster/health'
Invoke-EsLab GET '_cat/indices/lab-films-*?format=json'
Invoke-EsLab GET '_nodes/stats/jvm,thread_pool?filter_path=nodes.*.jvm.mem.heap_used_percent,nodes.*.thread_pool.search'
Invoke-EsLab POST 'lab-films-v1/_search' '{"profile":true,"query":{"match":{"title":"galaxy"}}}'
```

Heap chứa object của JVM, hệ điều hành còn cần RAM cho cache tệp Lucene. Heap tăng rồi giảm sau GC là hiện tượng thường gặp. Nếu mức thấp nhất sau GC ngày càng tăng và hàng đợi search dài, kiểm tra truy vấn aggregation nhiều bucket và số lượng request đồng thời. Rejected là bộ đếm tích lũy, đo mức tăng theo thời gian. Profile thêm chi phí đo, dùng để tìm nút xử lý đắt trên mẫu truy vấn. So sánh took với thời gian client thực tế để biết khoảng nào nằm ngoài xử lý của ES.

## 15 phút viết truy vấn

Tìm phim có chữ galaxy trong title, trạng thái OPEN, điểm tối thiểu 8. Xếp điểm cao trước. Thử thay galaxy bằng galaxi và giải thích tại sao kết quả thay đổi. Nêu lý do phim 44 vắng mặt.

<details>
<summary>Kiểm tra sau khi tự viết</summary>

```powershell
Invoke-EsLab POST 'lab-films-v1/_search' '{"sort":[{"rating":"desc"}],"query":{"bool":{"must":[{"match":{"title":{"query":"galaxy","fuzziness":"AUTO"}}}],"filter":[{"term":{"status":"OPEN"}},{"range":{"rating":{"gte":8}}}]}}}'
```

42 thỏa dù tên là Blue Galaxy hoặc Green Galaxy sau bài 5. Với AUTO, galaxi vẫn có thể tìm được. Nếu bỏ fuzziness, từ đã phân tích galaxi không khớp galaxy. 44 bị loại vì UPCOMING. Sắp xếp theo rating khiến điểm liên quan không còn là tiêu chí sắp xếp chính.

</details>

## 20 phút phân tích sự cố thật của một API giả định

Sau khi sửa tên phim, màn hình chi tiết đã hiển thị tên mới, còn tìm kiếm vẫn hiện tên cũ. Trình bày cách phân biệt lỗi của Redis, PostgreSQL, listener, Elasticsearch và client. Bạn được cung cấp các quan sát sau.

| Nguồn | Giá trị |
|---|---|
| PostgreSQL | version 2 |
| Redis chi tiết | không có key |
| ES GET theo id | version 2 |
| ES search | version 1 |
| Sau refresh | search thấy version 2 |

<details>
<summary>Đáp án phân tích</summary>

DB đã cập nhật, key cache trống có thể khiến màn hình chi tiết đọc DB. ES GET thấy phiên bản mới nên tại mốc đo, tài liệu đã tới ES. Search chuyển sang bản mới sau refresh phù hợp hiện tượng near real time. Nếu GET vẫn thấy version 1 sau nhiều lần refresh, kiểm tra đúng index, id, log listener và event backlog. Nếu cả hai đều đúng nhưng UI cũ, đối chiếu response HTTP thực với state trình duyệt. Trong hệ thống có nhiều node, ghi rõ mốc đo và bản shard được đọc khi điều tra.

</details>

## 10 phút thiết kế

Phỏng vấn viên hỏi “Tại sao đã có Redis vẫn dùng Elasticsearch?”. Hãy vẽ ba đường đọc. Đường chi tiết dùng key theo ID và đọc bù từ DB khi miss. Đường tìm kiếm cần hiểu token, lỗi gõ và thứ hạng. Đường chốt mua lấy trạng thái hợp lệ từ nguồn có thẩm quyền và kiểm tra tranh chấp tại DB. Với mỗi đường hãy nói điều xảy ra khi Redis hoặc ES ngừng hoạt động.

**Tự chấm 10 điểm.** Mỗi khả năng sau 2 điểm nếu vừa giải thích được vừa đưa ra phép đo hoặc ví dụ. Phân biệt term và match, dự đoán bool filter, giải thích thứ hạng, phân biệt refresh với đồng bộ, mô tả fallback trong movie-service. Trừ một điểm nếu dùng số hiệu năng giả định như số liệu đã chạy.

[Mục lục Elasticsearch](README.md) · [Redis](../redis-caching/README.md) · [Database](../database/README.md)
