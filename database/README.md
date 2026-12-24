# Database cho Java Backend 2 năm kinh nghiệm

Bắt đầu bằng câu hỏi “Hai khách mua cùng A1 thì DB đảm bảo điều gì?”. Đến bài 21, hãy chứng minh câu trả lời bằng hai kết nối thật.

## Đọc trước khi mở SQL

Hãy hình dung bạn đang viết API lịch sử đặt vé. Khi tắt ứng dụng, các object Java trong bộ nhớ biến mất. Lần khởi động tới, ứng dụng cần lấy lại được đơn cũ. Đồng thời, hai bản ứng dụng có thể cùng bán vé. Chúng cần thống nhất ai đã mua ghế A1 ngay cả khi mỗi bản đang chạy trên một máy riêng.

**Database** là tập dữ liệu được tổ chức để khai thác. **DBMS** là phần mềm quản lý dữ liệu đó. Trong dự án, PostgreSQL nhận câu lệnh, tìm cách thực thi, kiểm tra các quy tắc khi ghi và phối hợp nhiều kết nối. **SQL** là ngôn ngữ dùng để diễn đạt yêu cầu với hệ quản trị quan hệ.

### Đọc một câu SQL đầu tiên

```sql
SELECT id, total_amount
FROM booking
WHERE user_id = 'an'
ORDER BY total_amount DESC;
```

Đọc từ FROM để xác định nguồn dữ liệu. WHERE giữ hai đơn của An. SELECT lấy mã đơn và tiền. ORDER BY sắp số tiền giảm dần. Bạn có thể tự tính trước khi mở máy.

| id | total_amount |
|---:|---:|
| 1 | 150000 |
| 2 | 80000 |

Nếu thay SELECT id, total_amount bằng SELECT count(*) và bỏ ORDER BY, bạn sẽ nhận một dòng duy nhất chứa số 2. Đó là khác biệt đầu tiên giữa lấy danh sách và tính một chỉ số trên danh sách. Hãy giữ ví dụ này trong đầu khi sang [bài 1 về mô hình quan hệ](01-mo-hinh-quan-he-va-thiet-ke-erd.md).

### Một lần gọi API đi tới đâu?

Trong ứng dụng Java, controller nhận yêu cầu, service quyết định nghiệp vụ, repository mô tả dữ liệu cần lấy. Hibernate có thể dịch truy vấn từ entity sang SQL. Driver JDBC chuyển lệnh qua kết nối tới PostgreSQL. PostgreSQL chọn cách đọc dữ liệu rồi trả tập dòng. Ứng dụng chuyển những dòng này thành object hoặc DTO để trả cho client.

Nếu API chậm, từng bước trên đều có thể làm bạn mất thời gian. Bài 15 dạy đo phần SQL, bài 25 giải thích vì sao một lần gọi repository có thể phát sinh nhiều lệnh và bài 26 giải thích thời gian chờ trước khi SQL đến DB.

## Chạy bài tập

Dùng PostgreSQL riêng để học. Với Docker Desktop đang chạy, mở PowerShell ở gốc repo và chạy từng dòng.

```powershell
docker run --name cinema-study -e POSTGRES_HOST_AUTH_METHOD=trust -d postgres:16
docker cp database/lab.sql cinema-study:/tmp/lab.sql
docker exec -it cinema-study psql -U postgres
```

Container này chỉ dùng cục bộ, không mở cổng ra host. Khi vào psql, gõ **\i /tmp/lab.sql** một lần. Nếu đã có PostgreSQL, mở [lab.sql](lab.sql) trong DBeaver và chạy cả file trên cùng connection với bài học, bật auto-commit. Dùng phiên mới khi muốn làm lại. Bảng TEMP biến mất khi đóng phiên. Bài hai phiên có hướng dẫn riêng.

Lab rút gọn ID thành số nguyên thay UUID. An có đơn 1 đã xác nhận gồm hai ghế và đơn 2 đang chờ. Bình đã check-in đơn 3. Chi có đơn 4 hết hạn thiếu ghế để tập tìm lỗi. Đơn vị tiền là VND. Bắt đầu bằng SELECT * FROM booking ORDER BY id; rồi dự đoán kết quả trước khi chạy mỗi bài.

## Lịch học

Mỗi buổi 45–60 phút. Đọc cơ chế, tự viết lại ví dụ, thay một điều kiện rồi trả lời câu hỏi khi đóng tài liệu. Với bài Java, mở thêm code và ghi lại SQL Hibernate phát sinh. Ưu tiên bài 1–28 khi sắp có lịch phỏng vấn.


### Tuần 1 · Thiết kế và SQL

- [ ] [1. Mô hình quan hệ và thiết kế ERD](01-mo-hinh-quan-he-va-thiet-ke-erd.md)
- [ ] [2. Khóa và ràng buộc toàn vẹn](02-khoa-va-rang-buoc-toan-ven.md)
- [ ] [3. Chuẩn hóa và dữ liệu lịch sử](03-chuan-hoa-va-du-lieu-lich-su.md)
- [ ] [4. Kiểu dữ liệu và thời gian](04-kieu-du-lieu-va-thoi-gian.md)
- [ ] [5. SELECT và NULL](05-select-va-null.md)
- [ ] [6. JOIN và số dòng kết quả](06-join-va-so-dong-ket-qua.md)
- [ ] [7. GROUP BY và doanh thu](07-group-by-va-doanh-thu.md)

### Tuần 2 · Truy vấn và index

- [ ] [8. Subquery CTE và phép tập hợp](08-subquery-cte-va-phep-tap-hop.md)
- [ ] [9. Window function](09-window-function.md)
- [ ] [10. Phân trang và cursor](10-phan-trang-va-cursor.md)
- [ ] [11. INSERT UPDATE DELETE và UPSERT](11-insert-update-delete-va-upsert.md)
- [ ] [12. B-tree và chi phí index](12-b-tree-va-chi-phi-index.md)
- [ ] [13. Index ghép và index một phần](13-index-ghep-va-index-mot-phan.md)
- [ ] [14. Chọn loại index và tìm kiếm](14-chon-loai-index-va-tim-kiem.md)

### Tuần 3 · Hiệu năng và tranh chấp

- [ ] [15. EXPLAIN ANALYZE và tối ưu SQL](15-explain-analyze-va-toi-uu-sql.md)
- [ ] [16. Thuật toán JOIN](16-thuat-toan-join.md)
- [ ] [17. ACID và ranh giới transaction](17-acid-va-ranh-gioi-transaction.md)
- [ ] [18. MVCC và isolation](18-mvcc-va-isolation.md)
- [ ] [19. Khóa bi quan và khóa lạc quan](19-khoa-bi-quan-va-khoa-lac-quan.md)
- [ ] [20. Deadlock và chờ khóa](20-deadlock-va-cho-khoa.md)
- [ ] [21. Chống bán trùng ghế](21-chong-ban-trung-ghe.md)

### Tuần 4 · Spring và JPA

- [ ] [22. Spring Transactional và propagation](22-spring-transactional-va-propagation.md)
- [ ] [23. JPA persistence context và flush](23-jpa-persistence-context-va-flush.md)
- [ ] [24. Mapping quan hệ và cascade](24-mapping-quan-he-va-cascade.md)
- [ ] [25. N cộng một và fetch plan](25-n-cong-mot-va-fetch-plan.md)
- [ ] [26. JDBC HikariCP và batching](26-jdbc-hikaricp-va-batching.md)
- [ ] [27. Flyway và triển khai không gián đoạn](27-flyway-va-trien-khai-khong-gian-doan.md)
- [ ] [28. Outbox Inbox và idempotency](28-outbox-inbox-va-idempotency.md)

### Tuần 5 · Vận hành và hệ thống phân tán

- [ ] [29. WAL checkpoint và phục hồi](29-wal-checkpoint-va-phuc-hoi.md)
- [ ] [30. VACUUM và thống kê](30-vacuum-va-thong-ke.md)
- [ ] [31. Partition và vòng đời dữ liệu](31-partition-va-vong-doi-du-lieu.md)
- [ ] [32. Replication sharding và consistency](32-replication-sharding-va-consistency.md)
- [ ] [33. Redis cache và tính nhất quán](33-redis-cache-va-tinh-nhat-quan.md)
- [ ] [34. SQL injection và phân quyền](34-sql-injection-va-phan-quyen.md)
- [ ] [35. Kiểm thử database với Spring](35-kiem-thu-database-voi-spring.md)

## Tuần 6 · [Thi thử 60 phút và tự chấm](mock.md)

Làm lại câu sai sau 48 giờ với dữ liệu khác. Khi kể dự án, phân biệt điều đã đọc trong code, điều tự kiểm chứng trong lab và phương án đề xuất.
