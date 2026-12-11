# API backend cho dashboard

Tài liệu mô tả các API trong source backend hiện tại và chỉ rõ phần cần
chuyển đổi sang firmware MQTT. **Backend vẫn dùng HTTP để điều khiển ESP32
trong khi firmware đã bỏ API HTTP bơm**; việc cập nhật tài liệu không đồng
nghĩa backend đã hỗ trợ MQTT commands/ACK/status hay WebSocket.

Tài liệu liên quan:

- [wifi-setup.md](wifi-setup.md): user cấu hình Wi-Fi và Device ID trên ESP32.
- [mqtt-control.md](mqtt-control.md): hợp đồng MQTT firmware đã triển khai.
- [multi-device.md](multi-device.md): hướng dẫn phía backend triển khai nhiều thiết bị.

Base URL mặc định là `http://localhost:8081`. Gửi `Content-Type: application/json` khi request có JSON body.
Các thời điểm như `startedAt` và `recordedAt` dùng ISO 8601 UTC. Tham số ngày dùng `yyyy-MM-dd`.
Lịch tưới và thống kê dùng `APP_TIMEZONE`, mặc định `Asia/Ho_Chi_Minh`. Ngày dự báo dùng `WEATHER_TIMEZONE`.

Lỗi nghiệp vụ dùng `application/problem+json` và có trường `code`.

```json
{ "status": 409, "detail": "Đã hết nước, cần bổ sung nước vào bể.", "code": "WATER_EMPTY" }
```

Frontend có thể hiển thị `detail` và xử lý theo `code` khi trường này có mặt. Tham số không hợp lệ hoặc JSON sai cú pháp trả `400` và có thể thiếu `code`. Phản hồi `204` có body rỗng.

## 1. Điều khiển bơm: hiện trạng và chuyển sang MQTT

### 1.1. API còn trong source backend hiện tại

| Method | Đường dẫn | Ý nghĩa ở backend cũ |
| --- | --- | --- |
| GET | `/api/pump/status` | Đọc trạng thái qua HTTP từ một ESP32 và trả lượt tưới đang chạy. |
| POST | `/api/pump/on` | Bật bơm; body có thể là `{"durationSeconds":60}`. |
| POST | `/api/pump/off` | Tắt bơm theo logic lượt tưới của backend cũ. |
| POST | `/api/pump/auto` | Yêu cầu chuyển ESP32 về automatic. |

Các route trên vẫn tồn tại trong `PumpController`, nhưng
`Esp32PumpClient` còn gọi HTTP trực tiếp tới ESP32. Firmware hiện tại đã
xóa các route HTTP bơm trên thiết bị, nên **API backend này chưa điều khiển
được firmware MQTT mới**. Đổi `ESP32_BASE_URL` hay API key không khắc phục
được khác biệt giao thức.

Không coi response đồng bộ `200` hoặc `deviceReachable` của thiết kế cũ là
hợp đồng hoàn chỉnh cho luồng MQTT. Source backend cần được chuyển đổi như
[hướng dẫn tích hợp nhiều thiết bị](multi-device.md#11-những-điểm-backend-hiện-tại-phải-sửa).

### 1.2. API đề xuất sau khi backend hỗ trợ MQTT

Các endpoint sau **chưa có trong source backend hiện tại**:

| Method | Đường dẫn | Xử lý backend cần triển khai |
| --- | --- | --- |
| GET | `/api/devices/{deviceId}/pump/status` | Đọc snapshot nhận từ topic `status`, kèm online/freshness. |
| POST | `/api/devices/{deviceId}/pump/on` | Tạo lệnh `pump_on`, gửi durationSeconds xuống ESP32. |
| POST | `/api/devices/{deviceId}/pump/off` | Tạo lệnh `pump_off`. |
| POST | `/api/devices/{deviceId}/pump/auto` | Tạo lệnh `pump_auto`. |
| GET | `/api/devices/{deviceId}/commands/{commandId}` | Tra trạng thái và kết quả của lệnh đã gửi. |

Luồng điều khiển:

```text
App/Web → HTTP API backend → smartgarden/{deviceId}/commands → ESP32
App/Web ← WebSocket backend ← smartgarden/{deviceId}/acks, status ← ESP32
```

Backend kiểm tra quyền user trên thiết bị, tạo commandId, lưu lệnh trước
khi publish, đặt expiresAt rồi gửi MQTT QoS 1, retain=false. API nhận lệnh
nên trả `202 Accepted` kèm commandId, ví dụ:

```json
{
  "deviceId": "vuon-01",
  "commandId": "a47f1f92-31c3-4f96-8e2a-f2c784fd70bb",
  "status": "PENDING"
}
```

Đây là response **đề xuất của backend**, không phải payload ESP32 gửi.
`202` chỉ xác nhận tiếp nhận yêu cầu. App/web chỉ báo đã thực hiện khi có
ACK hợp lệ; không nhận ACK là chưa xác định kết quả, không phải chắc chắn
bơm chưa chạy. Retry có giới hạn bằng cùng commandId và cùng payload.

Các quy tắc firmware ảnh hưởng trực tiếp tới API:

- `pump_on`: duration là số nguyên 1–900 giây, thiếu/null mặc định 900.
  ESP32 tự dừng theo thời lượng; backend phải gửi duration xuống thiết bị.
- `pump_on` và `pump_auto` bắt buộc có expiresAt. Dùng Unix seconds hoặc
  UTC `YYYY-MM-DDTHH:mm:ssZ`, không gửi timestamp milliseconds/phần lẻ giây.
- `pump_off` giữ mode `manual_off`; nếu cần automatic, backend phải gửi
  một lệnh `pump_auto` riêng, không giả định firmware tự khôi phục.
- Giữ giới hạn 15 phút, nghỉ 60 giây, chặn hết nước. Điều kiện bơm trả qua
  ACK bằng code, không còn là HTTP status từ ESP32.
- Status vẫn được gửi khi DHT/BH1750 lỗi. Không dùng telemetry làm trạng
  thái tức thời vì mẫu cũ có thể được gửi bù khi mạng trở lại.

Chi tiết payload, mã ACK, lịch sử 16 lệnh và Last Will nằm trong
[mqtt-control.md](mqtt-control.md). Device ID, tương quan ACK, database,
phân quyền và WebSocket nằm trong [multi-device.md](multi-device.md).


## 2. Lịch tưới — `/api/schedules`

Các API quản lý lịch dưới đây vẫn mô tả source backend hiện tại. Phần job
thực thi lịch đang phụ thuộc điều khiển HTTP cũ; cần chuyển sang MQTT và
gắn deviceId trước khi chạy lịch với firmware mới. Chưa có API lịch theo
thiết bị chỉ nhờ thay đổi firmware.

Lịch lặp hằng tuần. Mỗi bản ghi là một khung giờ của một ngày. `dayOfWeek` là 1 cho thứ Hai đến 7 cho Chủ nhật. Một ngày có thể có nhiều khung giờ. `startTime` dùng giờ địa phương của vườn và được lưu đến phút.

| Method | Đường dẫn | Mô tả |
| --- | --- | --- |
| GET | `/api/schedules` | Danh sách lịch |
| POST | `/api/schedules` | Tạo một khung giờ cho nhiều ngày: `{"daysOfWeek":[1,3,5],"startTime":"06:00","durationSeconds":60,"enabled":true}` → 201, trả danh sách lịch vừa tạo |
| PUT | `/api/schedules/{id}` | Sửa một lịch: `{"dayOfWeek":1,"startTime":"06:30","durationSeconds":90,"enabled":true}` |
| PATCH | `/api/schedules/{id}/enabled` | Bật hoặc tắt một lịch bằng `{"enabled":false}` hoặc `{"enabled":true}`. Trả lịch sau cập nhật. |
| PATCH | `/api/schedules/enabled` | Bật hoặc tắt toàn bộ lịch với cùng body. Trả số lịch thực sự đổi trạng thái, ví dụ `{"updated":2}`. |
| DELETE | `/api/schedules/{id}` | Xóa một lịch và các lượt bỏ qua của lịch đó. Trả 204. |
| DELETE | `/api/schedules` | Xóa toàn bộ lịch và các lượt bỏ qua tương ứng. Trả 204. |
| GET | `/api/schedules/next` | Trả lượt sắp tới từ lịch đang bật và chưa bị bỏ qua. Trả 204 nếu không có lượt nào. |
| POST | `/api/schedules/next/skip` | Body rỗng. Trả lượt vừa bỏ qua, hoặc `404 NO_UPCOMING_SCHEDULE` nếu không có lượt sắp tới. |
| DELETE | `/api/schedules/{id}/skip?date=2026-11-27` | Hoàn tác bỏ qua theo ngày địa phương của lượt tưới. Trả 204. |

Tạo lịch mặc định `enabled: true`. Cập nhật bằng `PUT` cần gửi đủ bốn trường trong ví dụ. Một lịch trả về gồm `id`, `dayOfWeek`, `startTime`, `durationSeconds`, `enabled` và mảng `skippedDates`. ID lịch không tồn tại trả `404 SCHEDULE_NOT_FOUND`.

Bật tất cả sẽ bật cả những lịch đã tắt riêng trước đó. Tắt hoặc xóa lịch ngăn các lượt mới được job nhận xử lý. Nếu job đã nhận lượt trước khi tắt hoặc xóa, lượt đó vẫn có thể tiếp tục. Với firmware MQTT, thao tác dừng phải gửi `pump_off` tới đúng thiết bị qua backend đã chuyển đổi; route `/api/pump/off` hiện tại chưa thực hiện được luồng đó.

Sau khi áp dụng migration `03`, xóa một lịch hoặc xóa toàn bộ đều giữ nguyên lịch sử tưới, kể cả `scheduleId` đã ghi.

Ví dụ phản hồi của `GET /api/schedules/next`.

```json
{ "scheduleId": 3, "startsAt": "2026-11-26T23:00:00Z", "dayOfWeek": 5, "startTime": "06:00:00", "durationSeconds": 60 }
```

Mỗi lịch được job nhận xử lý tối đa một lần mỗi ngày. Backend quét lịch với khoảng chờ mặc định 10 giây, cấu hình bằng `WATERING_SCHEDULER_INTERVAL_MS`.

- Hai khung giờ trong cùng một ngày phải cách nhau ít nhất bằng thời lượng của khung trước cộng `PUMP_COOLDOWN_SECONDS` (mặc định 60 giây). Quy tắc này áp dụng cả với lịch đang tắt. Khung bị trùng trả `409 SCHEDULE_CONFLICT`.
- Lượt đã quá `WATERING_MISFIRE_GRACE_SECONDS` (mặc định 120 giây) sẽ không được chạy bù hoặc ghi vào lịch sử.
- Khi job nhận lượt mà không tưới được, backend ghi `SKIPPED` hoặc `FAILED`. Lượt đó không được thử lại trong ngày.

## 3. Thống kê — `/api/statistics`

Hai tham số `from` và `to` đều bắt buộc. Khoảng ngày gồm cả hai đầu, tối đa `STATISTICS_MAX_RANGE_DAYS` (mặc định 31). Khoảng đảo ngược trả `400 INVALID_RANGE`. Khoảng quá dài trả `400 RANGE_TOO_LARGE`.

### `GET /api/statistics/sensors?from=2026-11-20&to=2026-11-20&granularity=DAY`

Đặt `granularity=DAY` để vẽ theo ngày. Nếu bỏ tham số, backend gom theo giờ khi khoảng chọn tối đa 3 ngày và gom theo ngày khi dài hơn. `granularity=HOUR` chỉ dùng cho khoảng tối đa 14 ngày, quá giới hạn trả `400 GRANULARITY_TOO_FINE`.

```json
{
  "from": "2026-11-20", "to": "2026-11-20", "timezone": "Asia/Ho_Chi_Minh",
  "granularity": "DAY", "sampleCount": 4320,
  "summary": {
    "temperature": { "min": 21.5, "avg": 27.1, "max": 34.1 },
    "airHumidity": { "min": 48.0, "avg": 70.4, "max": 95.0 },
    "soil":        { "min": 22.0, "avg": 44.9, "max": 78.0 },
    "light":       { "min": 0.0,  "avg": 8800.2, "max": 54000.0 }
  },
  "series": [
    { "time": "2026-11-19T17:00:00Z", "temperature": 27.1, "airHumidity": 70.4, "soil": 44.9, "light": 8800.2, "samples": 4320 }
  ]
}
```

`summary` tổng hợp cả khoảng chọn. Mỗi điểm trong `series` chứa giá trị trung bình và số mẫu của một khung. `time` là đầu khung theo múi giờ `timezone`, được trả dưới dạng UTC. Chẳng hạn `2026-11-19T17:00:00Z` tương ứng 00:00 ngày 20/11 tại Việt Nam. Khung không có mẫu vắng trong `series`. Nếu biểu đồ cần đủ ngày, thêm điểm `null` cho các ngày thiếu mẫu.

### `GET /api/statistics/watering?from=…&to=…`

Response gồm `from`, `to`, `timezone`, `totalCount`, `totalSeconds`, `bySource` và `byDay`. Mỗi phần tử `byDay` có `date`, `count`, `totalSeconds` và `bySource`. Mỗi phần tử `bySource` có `source` (`SCHEDULE`, `MANUAL` hoặc `AUTO`), `count` và `totalSeconds`.

Dùng `byDay[]` để vẽ biểu đồ theo ngày. Ngày không có lượt tưới vẫn xuất hiện với `count: 0` và `totalSeconds: 0`. Backend phân ngày theo lúc bắt đầu lượt tưới, tính cả lượt đang chạy và bỏ qua các lượt `SKIPPED` hoặc `FAILED`.

### `GET /api/statistics/watering/runs?from=…&to=…[&includeAttempts=true]`

Từng lượt tưới, mới nhất trước (tối đa 1000). `includeAttempts=true` để xem cả lượt bị bỏ qua / lỗi
(`status = SKIPPED | FAILED`).

```json
[
  {
    "logId": 42,
    "source": "SCHEDULE",
    "status": "FINISHED",
    "startedAt": "2026-11-25T23:00:00Z",
    "endedAt": "2026-11-25T23:01:00Z",
    "durationSeconds": 60,
    "stopReason": "DURATION_REACHED",
    "scheduleId": 7,
    "estimated": false,
    "message": null
  }
]
```

Mặc định trả lượt `RUNNING` và `FINISHED` có thời điểm bắt đầu thuộc khoảng chọn. Lượt đang chạy có `endedAt: null` và `durationSeconds` là thời gian đã chạy đến lúc truy vấn. Lượt `SKIPPED` hoặc `FAILED` có thời lượng 0. `scheduleId` dành cho lượt theo lịch. Lượt `AUTO` suy ra từ cảm biến có `logId: null`.

Nguồn dữ liệu của từng lượt

- `SCHEDULE` và `MANUAL` lấy từ `watering_log`, với `estimated: false`. Thời lượng tính theo mốc bắt đầu và kết thúc mà backend ghi nhận. Nếu firmware tự ngắt trước, mốc kết thúc có thể muộn hơn thời điểm ngắt thực tế.
- `AUTO` trong backend hiện tại được suy ra từ chuỗi mẫu `pump_status` bật không trùng với lượt đã ghi trong `watering_log`. Không có nghĩa mọi lượt này đều do rule tự động: dữ liệu legacy có thể gồm lệnh HTTP trực tiếp, còn khi tích hợp MQTT cần tương quan với command và status. Thời lượng là ước lượng (`estimated: true`). Lượt rất ngắn có thể rơi giữa hai lần lấy mẫu và không xuất hiện.

Firmware hiện chưa gửi thời điểm lấy mẫu; telemetry ngoại tuyến được gửi bù.
Vì vậy thống kê suy ra từ thời điểm backend nhận mẫu có thể lệch thời gian
thực tế. Khi chuyển sang nhiều thiết bị, mọi truy vấn phải lọc deviceId và
phân biệt received time với measured time, xem [multi-device.md](multi-device.md).

## 4. Thời tiết — `GET /api/weather/forecast?hours=24`

Dự báo cho vị trí vườn, mặc định Hà Nội. `hours` mặc định 24, hợp lệ từ 1 đến 72. Giá trị ngoài khoảng trả `400 INVALID_HOURS`. `hourly` trả tối đa số giờ yêu cầu, tính từ mốc giờ hiện tại trong phạm vi dữ liệu còn sẵn. `daily` trả dự báo theo ngày từ nguồn, mặc định ba ngày tính cả ngày hiện tại.

Backend lưu dự báo trong bộ nhớ theo `WEATHER_CACHE_TTL` (mặc định 30 phút). Khi nguồn dự báo lỗi, backend dùng dữ liệu đã lưu với `stale: true`. Nếu chưa có dữ liệu đã lưu, API trả `503 WEATHER_UNAVAILABLE`.

```json
{
  "location": "Hà Nội", "latitude": 21.0285, "longitude": 105.8542,
  "fetchedAt": "2026-11-26T01:05:00Z", "stale": false,
  "current": { "time": "2026-11-26T01:00:00Z", "temperature": 24.1, "humidity": 78.0, "precipitation": 0.0, "weatherCode": 3, "description": "Nhiều mây" },
  "hourly": [ { "time": "2026-11-26T01:00:00Z", "temperature": 24.0, "precipitationProbability": 20, "precipitation": 0.0, "weatherCode": 3, "description": "Nhiều mây" } ],
  "daily":  [ { "date": "2026-11-26", "temperatureMax": 27.5, "temperatureMin": 20.1, "precipitationProbabilityMax": 40, "precipitationSum": 1.2, "weatherCode": 61, "description": "Mưa nhỏ" } ],
  "attribution": "Weather data by Open-Meteo.com (https://open-meteo.com)"
}
```

Dự báo phục vụ hiển thị trên dashboard. Hiển thị trường `attribution` để ghi nguồn. Endpoint miễn phí mặc định dành cho mục đích phi thương mại. [Điều khoản Open-Meteo](https://open-meteo.com/en/terms)

## 5. Thông báo — `/api/notifications`

| Method | Đường dẫn | Mô tả |
| --- | --- | --- |
| GET | `/api/notifications?unreadOnly=true` | Tối đa 50 thông báo mới nhất. Bỏ `unreadOnly` để xem cả đã đọc và chưa đọc. |
| POST | `/api/notifications/{id}/read` | Body rỗng. Trả thông báo sau cập nhật hoặc `404 NOTIFICATION_NOT_FOUND`. |
| POST | `/api/notifications/read-all` | Body rỗng. Trả số thông báo được đánh dấu đã đọc, ví dụ `{"updated": 2}`. |

Mỗi thông báo có `id`, `type`, `message`, `createdAt` và `read`. Loại `WATER_EMPTY` yêu cầu bổ sung nước. Loại `DEVICE_ERROR` báo lỗi khi backend không tắt được bơm hoặc không khôi phục được chế độ tự động. Backend gộp các thông báo cùng loại khi đã có một thông báo chưa đọc.

## 6. Chỉ số cảm biến mới nhất — `GET /api/sensor-readings/latest`

Trả mẫu mới nhất đã lưu trong PostgreSQL. Nếu chưa có mẫu, trả `404` với body rỗng.

```json
{
  "recordedAt": "2026-11-26T01:00:00Z",
  "temperature": 27.1,
  "airHumidity": 70.4,
  "soil": 44.9,
  "light": 8800.2,
  "pumpStatus": 0,
  "waterStatus": 1
}
```

`pumpStatus` là 1 khi bơm đang chạy và 0 khi đã tắt. `waterStatus` lấy từ telemetry MQTT, với 1 là còn nước, 0 là hết nước và `null` là thiếu dữ liệu. Backend lưu mẫu ngay khi nhận message từ topic MQTT. Các giá trị `waterStatus` còn thiếu ở bản ghi cũ được giữ nguyên.

Endpoint hiện tại lấy mẫu mới nhất toàn hệ thống, chưa tách theo deviceId.
Không dùng nó để hiển thị dữ liệu của thiết bị được chọn khi có nhiều ESP32.
Trường `recordedAt` hiện là giờ backend nhận/lưu mẫu, không phải giờ đo do
ESP32 cung cấp. API theo thiết bị được đề xuất trong [multi-device.md](multi-device.md).

## Triển khai

1. Chuẩn bị Java 21 và Docker Compose. Dùng [`.env.example`](../.env.example) làm mẫu rồi xuất các biến vào môi trường của terminal. Với Bash, khai báo bằng `export` trong `env.sh`, đặt giá trị chứa khoảng trắng trong dấu nháy, rồi chạy `source ./env.sh` từ thư mục gốc. Xuất cả nhóm `SPRING_DATASOURCE_*` để backend kết nối PostgreSQL và cấu hình `MQTT_HOST`, `MQTT_PORT`, `MQTT_TOPIC` cho HiveMQ.
2. Với firmware mới, backend và ESP32 phải dùng cùng broker truy cập được từ hai phía. Subscriber/publisher MQTT cần được triển khai theo [mqtt-control.md](mqtt-control.md); giới hạn phải khớp [config.h](../include/config.h): tối đa 900 giây, nghỉ 60 giây. `ESP32_BASE_URL` và `ESP32_API_KEY` chỉ còn thuộc client HTTP legacy trong source backend, không phải cấu hình để điều khiển firmware mới. Backend hiện chỉ nhận telemetry; các subscription ACK/status, publisher commands và cấu hình đi kèm cần bổ sung theo [multi-device.md](multi-device.md).
3. Khởi động PostgreSQL từ thư mục gốc bằng `docker compose up -d postgres`. Database mới tự chạy `01`, `02` và `03`. Với database đã có, chạy `02` nếu chưa áp dụng, rồi chạy `03` **trước khi sử dụng API xóa lịch**. Ví dụ dưới đây dùng user và database `smartgarden` từ file mẫu. Các file SQL đã được Compose gắn vào container.

   ```bash
   docker exec smartgarden-db psql -v ON_ERROR_STOP=1 -U smartgarden -d smartgarden -f /docker-entrypoint-initdb.d/02-schema.sql
   docker exec smartgarden-db psql -v ON_ERROR_STOP=1 -U smartgarden -d smartgarden -f /docker-entrypoint-initdb.d/03-preserve-watering-history.sql
   ```

   `03` giữ `scheduleId` cho các lần xóa từ lúc áp dụng migration. Các ID đã thành `null` do xóa trước đó cần dữ liệu gốc để khôi phục. [Migration 03](../db/init/03-preserve-watering-history.sql)
4. Vào `smart-garden-backend` và chạy `bash ./mvnw spring-boot:run` trên Bash hoặc `.\mvnw.cmd spring-boot:run` trên PowerShell. Backend kiểm tra schema khi khởi động. Có thể kiểm tra API database bằng `GET /api/schedules` và `GET /api/sensor-readings/latest` (404 nếu chưa có mẫu). Backend khởi động được hoặc nhận telemetry không chứng minh điều khiển MQTT đã hoạt động; `/api/pump/status` legacy không đọc được trạng thái firmware mới qua HTTP.
5. Sau khi triển khai MQTT/nhiều thiết bị, nghiệm thu bằng cách gửi command, nhận ACK đúng `(deviceId, commandId)`, theo dõi status và kiểm tra cách ly dữ liệu giữa hai ESP32. Các migration `01`–`03` hiện tại chưa tạo mô hình multi-device; cần migration mới, không sửa trực tiếp schema của database đang có bằng hướng dẫn mẫu. Xem danh sách bước nghiệm thu trong [multi-device.md](multi-device.md#13-thứ-tự-triển-khai-và-nghiệm-thu-backend).
