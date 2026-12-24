# 28. Outbox Inbox và idempotency

**DB commit nhưng Kafka lỗi thì làm sao?**

Ghi đơn và outbox_event trong cùng transaction. Relay lấy sự kiện, gửi Kafka rồi đánh dấu published_at. Nếu Kafka nhận nhưng DB chưa commit dấu đã gửi, lần sau có thể gửi lại. Consumer ghi processed_event và thay đổi nghiệp vụ trong cùng transaction, dùng event_id ổn định.

## Hai thao tác thành công độc lập tạo ra bốn kết quả

Đổi trạng thái đơn và gửi Kafka đi qua hai hệ thống khác nhau. Thử viết bảng sự thật trước khi quyết định thứ tự.
| DB commit | Kafka nhận | Điều người dùng có thể gặp |
|---|---|---|
| Có | Có | Luồng tiếp tục |
| Có | Chưa | Mua xong nhưng chưa có thông báo |
| Không | Có | Email xác nhận một đơn đã rollback |
| Không | Chưa | Yêu cầu thất bại trước khi có kết quả |

Outbox đưa ý định gửi thành một dòng nằm trong cùng DB với đơn. Khi giao dịch kết thúc, cả đơn lẫn ý định cùng được ghi hoặc cùng bị hủy. Việc truyền sang Kafka diễn ra sau đó. Thời gian từ created_at đến published_at là một phần độ trễ khách hàng có thể cảm nhận.

### Theo một sự kiện qua hai lần giao

Lần đầu consumer nhận e1, thêm e1 vào inbox, tạo thông báo rồi commit. Trước khi xác nhận offset thì tiến trình dừng. Lần hai consumer lại nhận e1. Khóa chống lặp đã tồn tại nên bỏ qua lần tạo thứ hai và tiếp tục xác nhận offset.

Nếu inbox commit trước khi tạo thông báo và tiến trình chết ngay giữa, lần sau sẽ bỏ qua một công việc chưa hề làm. Đây là lý do hai thay đổi DB phải chung transaction. Nếu nhiều loại consumer dùng chung inbox mà mỗi loại đều cần xử lý e1, cân nhắc khóa ghép (consumer_name,event_id).

### Thứ tự cũng quan trọng

Hai sự kiện khác id vẫn có thể đến sai thứ tự. Ví dụ sự kiện đơn hết hạn xuất hiện sau khi đơn đã xác nhận. Dedupe theo event_id chỉ xử lý lặp. Điều kiện chuyển trạng thái, version hoặc thứ tự theo aggregate còn cần thiết để tránh quay ngược trạng thái.

## Thực hành

```sql
CREATE TEMP TABLE inbox_demo(event_id text PRIMARY KEY);
INSERT INTO inbox_demo VALUES('e1') ON CONFLICT DO NOTHING RETURNING event_id;
INSERT INTO inbox_demo VALUES('e1') ON CONFLICT DO NOTHING RETURNING event_id;
```

Vì sao SKIP LOCKED vẫn có thể gửi lặp?

<details>
<summary>Đáp án và cách giải thích khi phỏng vấn</summary>

Nó giúp worker khác bỏ qua dòng đang khóa. Khi worker đầu rollback, dòng chưa đánh dấu lại khả dụng. Lần insert thứ hai trong lab trả rỗng nên bỏ qua tác động. Gọi dịch vụ ngoài vẫn cần idempotency key phía nhận. Đọc [OutboxRelay](../common-lib/src/main/java/com/cinema/common/outbox/OutboxRelay.java).

</details>

[Mục lục](README.md) · [Bài tiếp theo](29-wal-checkpoint-va-phuc-hoi.md)
