# 7. Thi thử Redis 35 phút

**10 phút viết lệnh.** Lưu phim 99 trong 60 giây, tăng số lượt xem, đưa phim vào bảng xếp hạng và xem hai phim đầu. Nếu tải lại DB mất 120 ms và 200 request tới trước khi ghi cache, dự đoán số lần gọi DB khi có và không có cơ chế gộp.

**15 phút phân tích.** Vẽ hai request cùng đọc và sửa phim. Đánh dấu commit, xóa cache, ghi cache. Tạo một thứ tự mà xóa sau commit vẫn trả dữ liệu sai. Giải thích vì sao TTL, version và đọc primary có tác dụng khác nhau.

**10 phút phỏng vấn.** Một pod chạy tốt, sau khi tăng lên 5 pod thì DB tăng CPU mỗi khi phim nổi tiếng hết hạn. Bạn sẽ đo gì? Khi kết nối Redis lỗi thì request có thể mất bao lâu trước khi xuống DB?

<details>
<summary>Đáp án và tiêu chí tự chấm</summary>

```redis
SET lab:movie:99 "Cinema" EX 60
INCR lab:views:99
ZINCRBY lab:ranking 1 movie99
ZREVRANGE lab:ranking 0 1 WITHSCORES
```

Nếu các request đều miss và không phối hợp, có thể phát sinh 200 lần đọc. Gộp hiệu quả trong một JVM còn một lượt cho nhóm đang chờ. Nếu chỉ gộp cục bộ trên 5 JVM, có thể có 5 loader chạy đồng thời cho cùng key trong đợt đầu.

Reader đã lấy v1 từ DB rồi tạm dừng. Writer commit v2 và xóa. Reader nạp lại v1. TTL chỉ giới hạn tuổi bản ghi cache kể từ lúc nạp. Version cần nơi giữ mốc mới để phát hiện ghi cũ. Đọc primary có thể bỏ qua cache trên đường yêu cầu dữ liệu vừa cập nhật.

Đo số lần thực thi loader theo key, số SELECT, connection pending, p95 và timeout của client. Ví dụ hai lần thử nối mỗi lần 300 ms, nghỉ 50 ms giữa hai lần rồi gọi DB 40 ms thì đã khoảng 690 ms. Kiểm tra timeout thực tế trước khi dùng con số trong phỏng vấn.

Tự chấm mỗi phần 3 điểm gồm dự đoán, giải thích cơ chế và kiểm chứng. Một điểm cuối nếu chỉ được đúng đoạn cache key của movie-service và lý giải khi nào hai yêu cầu dùng chung key.

</details>

[Mục lục Redis](README.md) · [Bắt đầu Elasticsearch](../elasticsearch/README.md)
