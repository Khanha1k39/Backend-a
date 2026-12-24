# 4. Vì sao một phim đứng trên phim khác?

## Hiểu BM25 bằng trực giác trước công thức

Khi người dùng gõ galaxy, hệ thống tìm tài liệu chứa term rồi tính mức liên quan. Trong trường title, galaxy xuất hiện ở 2 trong 3 phim. River chỉ xuất hiện ở 1. Một từ hiếm thường cung cấp thêm thông tin phân biệt. Nếu một mô tả dài lặp galaxy 100 lần, không nên tự động cho điểm cao gấp 100 lần mô tả chứa một lần.

- TF là số lần term xuất hiện trong field của một document. Điểm tăng dần với lợi ích giảm dần.
- IDF phản ánh độ hiếm của term trên tập document có field đang xét. Term càng phổ biến thì đóng góp thường càng nhỏ.
- Độ dài field ảnh hưởng mức chuẩn hóa. Một từ trùng trong tiêu đề 2 từ thường mang nhiều tín hiệu hơn một lần trùng trong mô tả dài.

### Tự tính một phiên bản rút gọn

```text
idf = ln(1 + (N - df + 0.5)/(df + 0.5))
K = k1 × (1 - b + b × độ_dài / độ_dài_trung_bình)
điểm tương đối = idf × tf / (tf + K)
```

Với N = 3, df = 2, idf xấp xỉ 0.47. Lấy k1 = 1.2 và b = 0.75. Hai tiêu đề có galaxy đều dài bằng trung bình 2 từ nên K là 1.2. Nếu tf bằng 1, phần tf là 0.455. Tăng lên 2 khi giữ K cố định thì thành 0.625. Công thức này minh họa một term, điểm thực tế còn phụ thuộc boost, cách kết hợp field, thống kê shard và cách mã hóa độ dài.

## Mô phỏng truy vấn Java của dự án

```powershell
Invoke-EsLab POST 'lab-films-v1/_search' '{"query":{"multi_match":{"query":"galaxi","fields":["title^3","director^2","genres^2","cast^2","description"],"fuzziness":"AUTO"}}}'
Invoke-EsLab POST 'lab-films-v1/_explain/42' '{"query":{"match":{"title":"galaxy"}}}'
```

Lab chưa lưu cast và dùng genres kiểu keyword để tiện thống kê, trong movie-service cả genres và cast là text. Khi tìm galaxi, galaxy là ứng viên do thay một ký tự cuối. AUTO mặc định cho phép 0 chỉnh sửa với độ dài 0–2, 1 với 3–5 và 2 với từ dài hơn. Việc mở rộng từ có giới hạn và làm tăng chi phí. Với từ khóa ngắn, thử chính xác trước để giảm nhiễu.

multi_match mặc định kiểu best_fields lựa chọn điểm field tốt nhất làm cơ sở. title^3 tăng trọng số title khi tính điểm, không bảo đảm mọi phim khớp tên luôn đứng trước mọi phim khớp mô tả. Dùng _explain với **đúng query** cần điều tra nếu muốn so sánh con số. Câu _explain trên cố tình tách riêng một field để dễ nhìn IDF, TF và độ dài.

## Đo xem thay đổi có tốt hơn

Giả sử người chấm chỉ coi 42 và 44 là liên quan với galaxy. Hệ thống trả 42,43,44. Precision@2 bằng 1/2 vì chỉ 42 đúng trong hai vị trí đầu. Recall@2 cũng bằng 1/2 vì tìm được một trong hai phim cần có. Reciprocal rank của truy vấn là 1 vì kết quả hữu ích đầu tiên nằm ở vị trí 1. Nếu vị trí đầu tiên đúng là 3 thì chỉ còn 1/3. MRR lấy trung bình chỉ số đó trên nhiều truy vấn.

**Bài tập.** Thử ba truy vấn galaxy, galaxi và An với boost title bằng 1 rồi 3. Ghi lại ID theo thứ tự và độ trễ. Nêu một truy vấn cải thiện và một truy vấn không thay đổi nếu có. Tránh so sánh _score tuyệt đối giữa hai từ khóa khác nhau.

[Bài 5 · Shard và Lucene](05-shard.md)
