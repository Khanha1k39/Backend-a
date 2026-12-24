# 3. Đọc Spring Cache như đọc một đoạn Java

## Bốn thành phần

Annotation là metadata. Proxy Spring đứng trước bean để kiểm tra metadata khi nhận lời gọi. CacheManager chọn vùng cache, ví dụ movieById. RedisCache dùng serializer để biến khóa và object thành byte trước khi gửi tới Redis. Khi đọc, serializer phải biết cách phục hồi kiểu dữ liệu mong muốn.

```java
@Cacheable(cacheNames = MovieCacheConfig.MOVIE_BY_ID_CACHE,
           key = "#id", sync = true)
```

Nếu id bằng 42, biểu thức SpEL #id lấy đối số 42. Cấu hình của dự án thêm tiền tố cinema:movie: và tên vùng với dấu phân tách mặc định. Khóa dự kiến là cinema:movie:movieById::42. Nếu cache có dữ liệu, proxy có thể trả thẳng kết quả mà không chạy thân hàm. Nếu gọi trực tiếp từ cùng object qua this thì trong chế độ proxy thông thường, lời gọi không đi qua interceptor.

## Ba cách gắn annotation

- Cacheable có thể bỏ qua việc gọi method khi hit. Phù hợp với đọc.
- CachePut luôn gọi method và dùng kết quả để cập nhật cache. Cần bảo đảm kiểu kết quả đúng với người đọc. Ghi DTO vào vùng đang lưu MovieCacheEntry có thể gây lỗi giải mã.
- CacheEvict loại key. Theo mặc định thao tác được thực hiện khi method hoàn tất thành công ở interceptor cache. Mốc này phụ thuộc vị trí proxy so với transaction. Muốn chắc chắn sau commit, cần thiết kế theo transaction, ví dụ listener AFTER_COMMIT.

sync = true yêu cầu provider phối hợp việc nạp cùng key. Hãy phân biệt nhiều thread trong cùng JVM và nhiều pod. Muốn kết luận có khóa xuyên pod cần kiểm tra CacheWriter và thử trên hai instance. Annotation một mình chưa chứng minh được điều đó.

## Bài đọc code có đáp án

Từ gốc repo, các lệnh này tìm phần quyết định hành vi. Bạn có thể đọc kết quả tóm tắt bên dưới ngay cả khi chưa cài Java.

```powershell
rg -n 'Cacheable|CacheEvict|key =' movie-service/src/main/java -g MovieCacheService.java
rg -n 'ttl|jitter' movie-service/src/main/resources/application.yml
rg -n 'prefixCacheNameWith|Serializer|handleCache' movie-service/src/main/java -g MovieCacheConfig.java
```

| Dữ liệu | Thành phần khóa | TTL cơ sở | Khoảng khi jitter ±20% |
|---|---|---:|---:|
| Phim tồn tại | id | 600 s | 480–720 s |
| Phim không tồn tại | id | 30 s | 24–36 s |
| Trang phim | status, genre, page, size | 300 s | 240–360 s |
| Danh sách thể loại | all | 900 s | 720–1080 s |

Status thiếu được thay bằng ALL. Genre được trim và chuyển chữ thường trong key. Hai truy vấn genre khác cách viết chỉ nên dùng chung key khi kết quả truy vấn cũng tương đương. Khi thêm sort hoặc ngôn ngữ, hãy xem chúng có làm kết quả thay đổi không. Nếu có, thêm thành phần tương ứng vào key.

Khi sửa phim 42 từ Action thành Drama, chỉ xóa trang Action hiện tại là thiếu. Phim có thể xuất hiện trên một trang Drama và làm các trang sau dịch vị trí. Dự án xóa riêng id rồi xóa toàn vùng danh sách và thể loại. Đổi lại lần đọc sau sẽ có nhiều miss.

## Kiểm chứng khi đã chạy ứng dụng dự án

Khối dưới dùng Redis của Compose, tách biệt với container lab. Chạy từ gốc dự án khi movie-service đã sẵn sàng và thay 42 bằng id đang có nếu cần.

```powershell
Invoke-RestMethod http://localhost:8081/api/movies/42
docker compose exec redis redis-cli --scan --pattern 'cinema:movie:movieById::*'
docker compose exec redis redis-cli TTL cinema:movie:movieById::42
Invoke-RestMethod http://localhost:8081/api/movies/42
```

Đặt breakpoint trong loadMovieById. Nếu ban đầu trống thì lần đầu đi qua repository. Lần hai trước khi hết hạn có thể bỏ qua thân hàm. Nếu TTL bằng -2, kiểm tra ID, cổng, Redis database đang chọn và lỗi ghi cache trong log trước khi kết luận proxy hỏng.

[Tiếp theo · Race condition](04-race.md)
