# 32. Replication sharding và consistency

**Vừa đặt xong lại thấy đơn cũ vì sao?**

Replica bất đồng bộ có thể chưa replay đến commit vừa ghi. Đọc cần thấy ngay thay đổi có thể đi primary hoặc đợi replica đạt vị trí WAL yêu cầu. Replication giữ bản sao. Sharding chia dữ liệu giữa các máy ghi. Chia theo showtime_id gom tranh chấp cùng suất về một nơi nhưng lịch sử cá nhân phải đọc nhiều shard.

## Một lần ghi đi qua nhiều máy

Primary tạo WAL, chuyển dữ liệu sang standby. Standby nhận, ghi bền và phát lại để bản sao có thể phục vụ truy vấn mới. Các mốc gửi, nhận, flush và replay khác nhau. Một bản ghi có thể đã bền ở máy phụ nhưng truy vấn ở đó vẫn chưa thấy trạng thái mới.

### Một tình huống read-after-write

09:00:00.000 primary xác nhận đơn 1. Đến 09:00:00.050 khách tải lại lịch sử từ replica. Nếu bản ghi vừa rồi chỉ được replay lúc 09:00:00.200 thì request ở mốc 50 ms vẫn có thể thấy trạng thái cũ. Chuyển lần đọc cần dữ liệu mới về primary là một cách đơn giản. Chỉ đợi cố định 100 ms không bảo đảm khi tải tăng.

### Đọc lag theo câu hỏi

So vị trí WAL hiện hành với replay_lsn để ước lượng lượng byte còn phải phát lại khi so trên cùng luồng WAL. Chênh lệch byte phải được đặt cạnh tốc độ ghi và phát lại. Một khoảng dài kể từ giao dịch cuối trên replica có thể do hệ thống không phát sinh ghi mới. Hãy kiểm tra cả hoạt động của primary trước khi kết luận replica chậm.

### Nếu một máy ghi không còn đủ

Sharding theo user_id làm truy vấn lịch sử rẻ, nhưng An và Bình có thể ở hai máy khác nhau khi cùng mua A1. Hai unique index độc lập không nhìn thấy nhau. Khi phân chia, hãy chỉ rõ máy nào có quyền quyết định cho cặp (showtime_id,seat_code) và cách định tuyến khi thêm hoặc chuyển shard.

## Thực hành

```sql
SELECT pg_is_in_recovery();
```

Một phim hot gây quá tải một shard, thêm replica có giải quyết hết không?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Replica giúp truy vấn đọc chấp nhận độ trễ. Ghi tranh cùng ghế vẫn tập trung. Đo tỷ lệ đọc ghi và chờ khóa. CAP đặt câu hỏi khi đứt liên lạc giữa các nút, nếu cần một quyết định bán duy nhất thì phía không xác nhận được quyền ghi có thể phải từ chối yêu cầu.

</details>

[Mục lục](README.md) · [Bài tiếp theo](33-redis-cache-va-tinh-nhat-quan.md)
