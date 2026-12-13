# Smart Garden Backend

Spring Boot điều khiển ESP32 qua MQTT. ESP32 thực thi lệnh và tự dừng bơm theo giới hạn của firmware. Backend quản lý đăng ký thiết bị, lịch tưới, trạng thái và lịch sử.

## Khởi động

Chuẩn bị Java 21, Maven và Docker Compose. Ở lần chạy đầu trên máy mới, sao chép cấu hình mẫu từ thư mục gốc:

```bash
cp .env.example .env
```

Với máy đã có cấu hình riêng, giữ `.env` đang dùng. Khi dùng volume PostgreSQL mới, chạy trong Bash hoặc Git Bash:

```bash
docker compose up -d postgres hivemq &&
  docker compose run --rm db-migrate &&
  mvn -f smart-garden-backend/pom.xml spring-boot:run
```

`db-migrate` đợi PostgreSQL sẵn sàng, tạo schema `smartgarden_mqtt` và áp dụng các file SQL còn thiếu. Nếu có lỗi, lệnh trả mã lỗi và backend chưa khởi động. Các bảng trong `public` giữ nguyên. Cấu hình mẫu kết nối `localhost:5434/smartgarden?currentSchema=smartgarden_mqtt`. Nếu dùng `.env` cũ, thêm `?currentSchema=smartgarden_mqtt` vào URL JDBC, hoặc dùng `&currentSchema=smartgarden_mqtt` nếu URL đã có tham số.

Khởi động bình thường:

```bash
docker compose up -d --wait &&
  mvn -f smart-garden-backend/pom.xml spring-boot:run
```

Service `db-migrate` thuộc profile `setup`. Spring Boot kiểm tra schema mỗi khi khởi động. Khi cần chuẩn bị hoặc nâng cấp schema, gọi riêng `docker compose run --rm db-migrate`.

Backend mặc định nghe cổng `8081`. Khi có ESP32, cả ESP32 và backend dùng cùng broker MQTT. Sau khi đăng nhập, gọi `POST /api/devices` với header `Authorization: Bearer <accessToken>`. Ví dụ body:

```json
{ "deviceId": "vuon-ban-cong-01", "displayName": "Vườn ban công" }
```

ID phải khớp chính xác với trang cài Wi-Fi của board, gồm 1–32 chữ cái, chữ số, dấu gạch ngang hoặc gạch dưới. Mỗi board trên cùng broker dùng một ID duy nhất.

Tài khoản đăng ký `deviceId` thành công đầu tiên sẽ sở hữu thiết bị trong backend. Nếu ID đã tồn tại, API trả `409 DEVICE_ALREADY_REGISTERED`. Quy tắc truy cập MQTT vẫn do broker quản lý. Ở broker, triển khai ACL để danh tính MQTT của từng board chỉ được đọc `commands` và gửi `telemetry`, `status`, `acks` của chính nó.

## Luồng backend

| Luồng                      | API và hành vi                                                                                                                                                                                                                                                |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Đăng ký thiết bị           | `POST /api/devices` đăng ký theo ID và tên hiển thị. `GET /api/devices` liệt kê thiết bị.                                                                                                                                                                     |
| Telemetry                  | MQTT `smartgarden/{id}/telemetry` → PostgreSQL. `GET /api/devices/{id}/sensor-readings/latest` và `/history?limit=100&before=...` đọc mẫu của board. `recordedAt` là giờ backend nhận mẫu.                                                                    |
| Trạng thái bơm             | `GET /api/devices/{id}/pump/status` trả snapshot, trạng thái kết nối, thời gian còn lại và lượt tưới đang hoạt động. Backend chờ status trực tiếp ở phiên MQTT hiện tại. Sau 45 giây thiếu status mới, trạng thái mất độ mới.                                 |
| Bật, tắt và chế độ tự động | `POST /api/devices/{id}/pump/on`, `/off`, `/auto` lưu lệnh rồi trả `202` cùng đường dẫn theo dõi. `/on` nhận `{"durationSeconds":30}`, mặc định tối đa 900 giây nếu bỏ thời lượng. `/off` giữ `manual_off`.                                                   |
| Kết quả lệnh               | `GET /api/devices/{id}/commands/{commandId}` đọc kết quả sau khi ghép ACK theo đúng cặp ID. Backend có thể gửi tối đa ba lần với cùng payload trong cửa sổ khoảng 25 giây. `TIMEOUT_UNKNOWN` nghĩa là chưa xác nhận được kết quả.                             |
| Lịch tưới                  | `/api/devices/{id}/schedules` hỗ trợ tạo, sửa, xóa, bật/tắt và bỏ qua lượt. Khi đến giờ, backend gửi `pump_on` kèm thời lượng cho board gắn với lịch.                                                                                                         |
| Thống kê và lịch sử tưới   | `GET /api/devices/{id}/statistics/sensors`, `/watering`, `/watering/runs` lọc theo thiết bị và khoảng ngày. Lượt manual/theo lịch được mở khi có ACK chấp nhận; lượt automatic được ghi khi backend quan sát được chuyển trạng thái bật trong mode automatic. |
| Thông báo                  | `GET /api/devices/{id}/notifications` và các route đánh dấu đã đọc. Cảnh báo hết nước và mất xác nhận dừng gắn với đúng board.                                                                                                                                |
| Thời tiết                  | `GET /api/weather/forecast` trả dự báo theo cấu hình vị trí của backend.                                                                                                                                                                                      |

Các API Java theo thiết bị dùng JWT và kiểm tra thiết bị thuộc tài khoản gọi. Route Java cũ `/api/pump*` dùng `SMART_GARDEN_DEFAULT_DEVICE_ID` nếu tài khoản sở hữu thiết bị mặc định, và đợi ACK tối đa 4 giây. Dùng đường dẫn `Location` trong phản hồi để kiểm tra tiếp nếu hết thời gian chờ. Để kết nối dashboard với backend này, proxy cần chuyển tiếp JWT của người dùng đến Java.

## Tài khoản và khu vườn

ID tài khoản, khu và lần gán thiết bị dùng `BIGINT` tự tăng. `deviceId` MQTT là chuỗi. Khi `smartgarden_mqtt` từng dùng ID UUID, `db-migrate` áp dụng [migration 06](src/main/resources/db/06-convert-uuid-ids-to-bigint.sql) để cấp ID số và giữ các liên kết. Dừng backend trước lần nâng cấp này. Sau khi nâng cấp, đăng nhập lại và tải lại danh sách khu.

Đặt `SMART_GARDEN_JWT_SECRET` bằng khóa ngẫu nhiên ít nhất 32 byte mã hóa Base64 để token hoạt động qua các lần khởi động. Khi bỏ trống, backend tạo khóa riêng cho mỗi phiên chạy. Access token hết hạn sau một giờ.

1. Người dùng gọi `POST /api/auth/register` hoặc `POST /api/auth/login` với `{"email":"user@example.com","password":"example-password"}`. Phản hồi chứa `accessToken`. Các yêu cầu của người dùng dùng header `Authorization: Bearer <accessToken>`.
2. Người dùng gọi `POST /api/devices` với `{"deviceId":"vuon-ban-cong-01","displayName":"Vườn ban công"}`. Backend lấy chủ sở hữu từ JWT. ID đã có trong hệ thống trả `409`, kể cả các bản ghi cũ chưa được cấp cho tài khoản.
3. Người dùng gọi `POST /api/gardens` với `{"name":"Vườn ban công"}`, rồi gọi `PUT /api/gardens/{gardenId}/device` với `{"deviceId":"vuon-ban-cong-01"}`. Khu mới có thể để trống cho đến khi được gán một ESP32. Chuyển thiết bị sang khu trống sẽ đóng lần gán trước và vô hiệu hóa lịch tưới cũ. Hãy đợi bơm và lệnh đang chờ kết thúc trước khi chuyển.

| API dùng JWT                                                                                                                             | Nội dung                                                                                                                       |
| ---------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| `GET /api/devices`                                                                                                                       | Các ESP32 thuộc tài khoản, bao gồm thiết bị chưa gán khu                                                                       |
| `GET /api/gardens` và `GET /api/gardens/{gardenId}`                                                                                      | Thông tin khu, `deviceId`, `latestReading`, trạng thái `pump` và `nextWatering`. Các trường liên quan đến thiết bị có thể rỗng |
| `GET /api/gardens/{gardenId}/sensor-readings/history`                                                                                    | Lịch sử cảm biến theo khu, hỗ trợ `before` và `limit`                                                                          |
| `GET /api/gardens/{gardenId}/watering/runs`                                                                                              | Lượt tưới theo khu, hỗ trợ `before` và `limit`                                                                                 |
| `/api/gardens/{gardenId}/pump/*`, `/commands/{commandId}`, `/schedules/**`                                                               | Điều khiển bơm, theo dõi lệnh và quản lý lịch tưới theo khu. Backend xác định ESP32 được gán cho khu khi nhận yêu cầu          |
| `PUT /api/schedules/{id}`, `PATCH /api/schedules/{id}/enabled`, `DELETE /api/schedules/{id}`, `DELETE /api/schedules/{id}/skip?date=...` | Thao tác trên một lịch bằng ID lịch. Backend tra ESP32 của lịch và kiểm tra quyền sở hữu                                       |

Dữ liệu có `deviceId` từ trước lần gán đầu tiên được hiển thị ở khu đầu tiên của thiết bị. Dữ liệu chưa có `deviceId` tiếp tục thuộc phạm vi dữ liệu cũ. Các lần gán tiếp theo chỉ nhận dữ liệu của khoảng thời gian ESP32 ở khu đó.

## Kiểm thử tích hợp

Đặt `SMART_GARDEN_TEST_DB_URL`, `SMART_GARDEN_TEST_DB_USER` và `SMART_GARDEN_TEST_DB_PASSWORD` cho PostgreSQL với quyền tạo schema kiểm thử. Cấu hình broker kiểm thử bằng `SMART_GARDEN_TEST_MQTT_HOST`, `SMART_GARDEN_TEST_MQTT_PORT`, `SMART_GARDEN_TEST_MQTT_USER` và `SMART_GARDEN_TEST_MQTT_PASSWORD`. Mặc định broker là `localhost:1883`. Chạy `mvn -f smart-garden-backend/pom.xml test`. Bài test chạy khi có `SMART_GARDEN_TEST_DB_URL`, tạo schema tạm và mô phỏng hai ESP32 qua MQTT.
