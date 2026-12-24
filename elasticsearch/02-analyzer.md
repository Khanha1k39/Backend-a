# 2. Từ chữ người dùng nhập đến danh sách phim

## Thử xây công cụ tìm kiếm trên giấy

Nếu lưu danh sách theo hướng phim → từ, tìm một chữ cần xem qua nhiều phim. Đảo chiều thành từ → phim, khi người dùng gõ galaxy ta đi thẳng đến danh sách chứa từ đó. Cấu trúc tra cứu ngược này gọi là inverted index. Giả sử chỉ xét title của ba phim trong bài 1.

| Term | ID document và vị trí tính từ 0 |
|---|---|
| blue | 42 ở 0, 43 ở 0 |
| galaxy | 42 ở 1, 44 ở 0 |
| river | 43 ở 1 |
| night | 44 ở 1 |

Tìm cả blue và galaxy là giao của hai danh sách nên còn 42. Tìm ít nhất một từ cho 42,43,44. Tìm theo cụm có thứ tự cần xét thêm vị trí. Trong công cụ thật, mỗi field có cấu trúc riêng, nên chữ galaxy trong description của 43 không giúp 43 khớp truy vấn chỉ xét title.

## Analyzer tạo term thế nào?

Trước tiên character filter có thể xử lý chuỗi đầu vào như loại thẻ HTML. Tokenizer xác định ranh giới token. Token filter có thể chuyển chữ thường, bỏ dấu hoặc thêm từ đồng nghĩa. Chuỗi xử lý này gọi là analyzer. Khi index và khi tìm, các bước cần tạo được term tương thích.

```powershell
Invoke-EsLab POST 'lab-films-v1/_analyze' '{"field":"title","text":"BLUE Galaxy!"}'
Invoke-EsLab POST 'lab-films-v1/_analyze' '{"field":"title.raw","text":"BLUE Galaxy!"}'
Invoke-EsLab POST 'lab-films-v1/_analyze' '{"field":"title","text":"Mùa Hè"}'
Invoke-EsLab POST '_analyze' '{"tokenizer":"standard","filter":["lowercase","asciifolding"],"text":"Mùa Hè"}'
```

Câu đầu dự kiến tạo blue, galaxy. Câu thứ hai giữ nguyên BLUE Galaxy! thành một token. Câu thứ ba với standard analyzer còn dấu mùa, hè. Câu cuối tạo mua, he. Tên trong _source vẫn giữ nguyên. Thử thay “Mùa Hè” bằng “Mua He” và tự xem trường hợp nào tạo cùng tập term.

## Vì sao bỏ dấu có thể giảm độ chính xác?

Mua, múa và mùa cùng có thể thành mua. Nếu chỉ lưu dạng bỏ dấu, điểm phân biệt có ích bị mất. Có thể giữ hai field con, một giữ dấu và một bỏ dấu. Khi người dùng gõ đúng dấu, ưu tiên field gốc. Nếu mục tiêu là gợi ý khi mới gõ gal, standard analyzer không tự sinh các tiền tố g, ga, gal. Edge n-gram tạo đoạn từ đầu, còn n-gram sinh cả đoạn giữa. Tạo càng nhiều đoạn thì index càng lớn và tốn thêm công lập chỉ mục.

### Quan sát term vector

```powershell
Invoke-EsLab POST 'lab-films-v1/_termvectors/42' '{"fields":["title"],"positions":true,"offsets":true,"term_statistics":true}'
```

Tìm field title, mục terms rồi kiểm tra position và term_freq. Vị trí dùng cho tìm cụm. Offset chỉ khoảng ký tự có thể dùng khi đánh dấu từ khớp. Thống kê term ở đây dựa trên shard, có thể ảnh hưởng bởi tài liệu đã xóa chưa được merge. Nếu quên manifest mapping, hỏi GET lab-films-v1/_mapping để xem kiểu field.

**Phỏng vấn.** Vì sao chạy _analyze với filter bỏ dấu xong vẫn không tìm ra phim bỏ dấu? Lệnh đó chỉ thử chuỗi phân tích trên đầu vào. Muốn thay term đã lưu cần cấu hình field dùng analyzer thích hợp và lập chỉ mục lại tài liệu cũ.

[Bài 3 · Query DSL](03-query.md)
