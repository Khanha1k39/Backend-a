# 6. Khi Redis đầy, chậm hoặc mất một máy

## Hai lý do một key biến mất

Expiration theo thời hạn của key. Redis kiểm tra hạn lúc truy cập và cũng tìm key hết hạn ở nền. Eviction xảy ra do áp lực bộ nhớ, một key còn hạn vẫn có thể bị loại nếu chính sách cho phép.

- noeviction từ chối lệnh cần tăng bộ nhớ khi vượt giới hạn, các lượt đọc hiện có thường vẫn chạy được.
- allkeys-lru ưu tiên loại key lâu chưa dùng theo ước lượng. Một lượt đọc gần đây ảnh hưởng lựa chọn.
- allkeys-lfu dùng ước lượng tần suất có suy giảm theo thời gian. Phim từng hot có thể dần mất ưu tiên.
- volatile-ttl xét key có hạn và ưu tiên thời gian còn lại ngắn. Khi không còn ứng viên đủ điều kiện, có thể bị lỗi ghi.

Compose của dự án đặt maxmemory 256mb, noeviction và appendonly yes. Nếu dùng cùng nơi cho cache phim và quyền giữ ghế, đổi sang allkeys-lru có thể loại quyền giữ trước hạn. Nên đánh giá từng loại dữ liệu trước khi đổi cấu hình chung.

## Đọc số liệu bằng tay

```redis
INFO memory
INFO stats
INFO persistence
CONFIG GET maxmemory-policy
MEMORY USAGE lab:m42
SLOWLOG GET 5
```

Container học dùng mặc định của image. Chạy bài 1 trước nếu muốn đo lab:m42. So used_memory với used_memory_rss để phân biệt bộ nhớ Redis quản lý và phần hệ điều hành ghi nhận. Nếu expired_keys tăng theo đợt, so lịch TTL. Nếu evicted_keys tăng, kiểm tra lượng ghi và chính sách bộ nhớ. Nếu keyspace_hits tăng 900 và keyspace_misses tăng 100 trong một phút, tỷ lệ hit đo ở server là 90% cho tập lệnh được đếm. Tách metric riêng theo endpoint vì nhiều service có thể dùng chung Redis. Slowlog đo thời gian thực thi lệnh ở server, không tính toàn bộ thời gian đi qua mạng.

## RDB, AOF và khởi động lại

RDB chụp trạng thái tại một mốc. Nếu snapshot gần nhất lúc 9:00, mất máy lúc 9:04, chỉ có snapshot đó thì có thể thiếu 4 phút thay đổi. AOF ghi lệnh thay đổi để phát lại. Với appendfsync everysec, sự cố có thể làm mất khoảng một giây ghi gần nhất trong điều kiện thông thường. AOF rewrite tạo lại biểu diễn gọn hơn. Khi fork để lưu nền, ghi nhiều trong thời gian đó có thể làm tăng bộ nhớ do copy-on-write. Lên kế hoạch cho cả đỉnh RAM ngoài giới hạn dữ liệu.

## Sentinel khác Cluster ở điểm nào?

Sentinel theo dõi primary và replica, điều phối failover và cho client biết primary hiện tại. Một primary vẫn chịu lượng ghi của tập dữ liệu. Redis Cluster chia không gian thành 16384 hash slot trên nhiều primary. Replica hỗ trợ thay thế khi máy giữ slot lỗi. Sao chép bất đồng bộ có thể làm mất ghi vừa được xác nhận trong failover.

Hai key lab:{show10}:A1 và lab:{show10}:A2 dùng cùng phần trong ngoặc nhọn để chọn slot. Điều này giúp thực hiện script nhiều ghế trên cùng slot, đổi lại suất siêu hot có thể dồn tải lên một primary. MOVED hướng client cập nhật nơi quản lý slot, ASK là chuyển hướng tạm trong quá trình chuyển slot. Client cần hỗ trợ cluster để xử lý hai trường hợp này.

[Tiếp theo · Thi thử](07-thi.md)
