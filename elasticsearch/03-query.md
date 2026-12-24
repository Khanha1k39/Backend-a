# 3. Dựng truy vấn như ghép điều kiện nghiệp vụ

## Phân biệt câu hỏi chính xác và câu hỏi liên quan

term tìm đúng term đã lưu. match phân tích câu hỏi trước khi tìm. match_phrase còn xét vị trí các token. Hãy dự đoán từng kết quả từ bảng đảo ở bài 2.

```powershell
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"term":{"title":"Galaxy"}}}'
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"match":{"title":"Galaxy"}}}'
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"term":{"title.raw":"Blue Galaxy"}}}'
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"match_phrase":{"title":"Galaxy Blue"}}}'
```

Câu đầu rỗng vì Galaxy viết hoa khác galaxy trong field đã phân tích. Câu thứ hai trả 42,44 theo tập ID. Câu thứ ba trả 42. Câu cuối rỗng vì từ đảo thứ tự ở slop mặc định 0. Nếu dùng match với nhiều token, toán tử mặc định thường là OR. Đổi operator thành and nếu cần đủ từ trong field đó.

## Dịch một yêu cầu sản phẩm

“Tìm phim có Galaxy trong tên, đang mở bán, điểm từ 8. Ưu tiên đạo diễn An. Ẩn phim thuộc nhóm Horror.” Trước tiên gạch chân những điều kiện loại ứng viên và những tín hiệu chỉ để xếp trước.

```powershell
Invoke-EsLab POST 'lab-films-v1/_search' '{"_source":["title","rating"],"query":{"bool":{"must":[{"match":{"title":"galaxy"}}],"filter":[{"term":{"status":"OPEN"}},{"range":{"rating":{"gte":8}}}],"must_not":[{"term":{"genres":"Horror"}}],"should":[{"match":{"director":"An"}}]}}}'
```

| Mệnh đề | Có ảnh hưởng tính hợp lệ? | Có góp điểm trong query context? |
|---|---|---|
| must | bắt buộc khớp | có |
| filter | bắt buộc khớp | không |
| must_not | bắt buộc không khớp | không |
| should | tùy minimum_should_match | có khi khớp |

Chỉ phim 42 thỏa mãn. Phim 44 rating tốt hơn nhưng chưa mở bán. Nếu đã có must hoặc filter, minimum_should_match mặc định là 0. Nếu chỉ có should và không có must hay filter, mặc định là 1. Bộ lọc có thể được lưu vào cache truy vấn tùy điều kiện, không có bảo đảm mọi filter đều được cache.

## Aggregation là thống kê trên tập nào?

```powershell
Invoke-EsLab POST 'lab-films-v1/_search' '{"size":0,"query":{"term":{"status":"OPEN"}},"aggs":{"by_genre":{"terms":{"field":"genres","size":10},"aggs":{"mean_rating":{"avg":{"field":"rating"}}}}}}'
```

size ngoài cùng bằng 0 nghĩa là bỏ danh sách phim trong phản hồi, vẫn tính thống kê. Phim 42 góp vào Sci-Fi và Adventure, mỗi nhóm có điểm trung bình 8.5. Drama có 43 với điểm 7.2. Tổng doc_count của ba bucket là 3 trong khi chỉ 2 phim OPEN. Với nhiều shard, terms lấy ứng viên theo shard nên top bucket có thể có sai số. Quan sát doc_count_error_upper_bound và sum_other_doc_count khi đánh giá.

**Tự làm.** Hãy tìm phim OPEN có rating dưới 8. Dùng filter status OPEN và range rating với lt bằng 8, kỳ vọng chỉ 43. Nếu thay filter status bằng should trong khi vẫn giữ range ở filter, trạng thái có còn bắt buộc không? Không, trừ khi nâng minimum_should_match hoặc chuyển lại vào filter.

[Bài 4 · Xếp hạng](04-ranking.md)
