# API backend cho dashboard

Base URL mặc định là `http://localhost:8081`. Gửi `Content-Type: application/json` khi request có JSON body.
Các thời điểm như `startedAt` và `recordedAt` dùng ISO 8601 UTC. Tham số ngày dùng `yyyy-MM-dd`.
Lịch tưới và thống kê dùng `APP_TIMEZONE`, mặc định `Asia/Ho_Chi_Minh`. Ngày dự báo dùng `WEATHER_TIMEZONE`.

Lỗi nghiệp vụ dùng `application/problem+json` và có trường `code`.

```json
{ "status": 409, "detail": "Đã hết nước, cần bổ sung nước vào bể.", "code": "WATER_EMPTY" }
```

Frontend có thể hiển thị `detail` và xử lý theo `code` khi trường này có mặt. Tham số không hợp lệ hoặc JSON sai cú pháp trả `400` và có thể thiếu `code`. Phản hồi `204` có body rỗng.

## 1. Điều khiển bơm — `/api/pump`

| Method | Đường dẫn | Mô tả |
| --- | --- | --- |
| GET | `/api/pump/status` | Trạng thái bơm đọc trực tiếp từ ESP32 + lượt tưới đang chạy |
| POST | `/api/pump/on` | Bật bơm. Gửi `{"durationSeconds": 60}` để chạy theo thời lượng. Body trống hoặc `durationSeconds: null` để bật đến khi bấm tắt, tối đa bằng giới hạn cấu hình. |
| POST | `/api/pump/off` | Tắt bơm (cả lượt đang chạy theo thời lượng hoặc theo lịch) |
| POST | `/api/pump/auto` | Trả ESP32 về chế độ tự động theo độ ẩm đất. Trả `409 RUN_IN_PROGRESS` nếu backend còn ghi nhận lượt đang chạy. |

`durationSeconds` hợp lệ từ 1 đến `PUMP_MAX_RUN_SECONDS` (mặc định 900 = 15 phút). "Bật đến khi bấm tắt"
vẫn bị chặn ở mức trần này để bơm không chạy vô hạn.

Các request thành công trả `200` cùng trạng thái bơm. `/off` và `/auto` dùng body rỗng.

```json
{
  "deviceReachable": true,
  "pumpRunning": true,
  "waterAvailable": true,
  "mode": "manual_on",
  "activeRun": {
    "id": 12, "source": "MANUAL", "startedAt": "2026-11-26T01:00:00Z",
    "requestedDurationSeconds": 60, "untilStopped": false,
    "autoStopAt": "2026-11-26T01:01:00Z", "remainingSeconds": 42
  },
  "message": null
}
```

- `activeRun = null` khi backend không có lượt tưới nào đang chạy.
- `untilStopped = true`: `requestedDurationSeconds = null`, `autoStopAt` là mức trần an toàn.
- `deviceReachable = false` khi không lấy được trạng thái hợp lệ từ ESP32. `pumpRunning` và `mode` là `null`. `waterAvailable` lấy từ mẫu cảm biến mới nhất nếu có `waterStatus`, hoặc trả `null`.

**Chế độ ESP32.** Khi kết thúc một lượt tưới do backend điều khiển, backend yêu cầu ESP32 khôi phục chế độ `automatic` nếu đó là chế độ trước khi tưới. Lệnh `/off` cũng khôi phục chế độ tự động nếu bơm vốn đang ở chế độ đó.

Thời lượng vượt giới hạn trả `400 INVALID_DURATION`. Các mã `RUN_IN_PROGRESS`, `PUMP_ALREADY_RUNNING`, `WATER_EMPTY`, `COOLING_DOWN` và `DEVICE_REJECTED` trả `409`. Các mã `DEVICE_UNREACHABLE`, `DEVICE_UNAUTHORIZED` và `DEVICE_ERROR` trả `502`.

**Hết nước**

- Khi bể đã cạn, ESP32 chặn bật bơm. Lệnh bật tay qua backend trả `409 WATER_EMPTY`. Lượt bật tay hoặc theo lịch bị từ chối vì hết nước được ghi `SKIPPED` và có thông báo `WATER_EMPTY`.
- Khi bể cạn giữa lúc tưới, ESP32 tự ngắt sau khi tín hiệu phao ổn định khoảng 1 giây. Nếu backend phát hiện bể cạn khi theo dõi lượt, backend đóng lượt với `status: FINISHED`, `stopReason: WATER_EMPTY` và tạo thông báo.
- Backend đọc trạng thái ESP32 khi đủ khoảng `PUMP_STATUS_POLL_SECONDS` (mặc định 5 giây) giữa các lần đọc. Nếu không đọc được, backend kiểm tra mẫu ThingSpeak mới nhất có thời điểm sau khi lượt bắt đầu. Phao nước tiếp tục hoạt động ngay cả khi backend mất kết nối.

## 2. Lịch tưới — `/api/schedules`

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

Bật tất cả sẽ bật cả những lịch đã tắt riêng trước đó. Tắt hoặc xóa lịch ngăn các lượt mới được job nhận xử lý. Nếu job đã nhận lượt trước khi tắt hoặc xóa, lượt đó vẫn có thể tiếp tục. Dùng `POST /api/pump/off` để dừng bơm đang chạy.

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
- `AUTO` suy ra từ chuỗi mẫu `pump_status` bật không trùng với lượt đã ghi trong `watering_log`. Nhóm này có thể gồm cả lượt bật trực tiếp qua API ESP32. Thời lượng là ước lượng (`estimated: true`). Lượt rất ngắn có thể rơi giữa hai lần lấy mẫu và không xuất hiện.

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

`SOIL_MOISTURE_LOW` đề nghị tưới khi mẫu mới nhất trong lần đồng bộ ThingSpeak có độ ẩm đất dưới `SOIL_MOISTURE_LOW_PERCENT` (mặc định 30%). Thông báo áp dụng độc lập với lịch tưới và trạng thái bơm. Sau khi đã đọc, một mẫu mới dưới ngưỡng có thể tạo thông báo tiếp theo.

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

`pumpStatus` là 1 khi bơm đang chạy và 0 khi đã tắt. `waterStatus` lấy từ ThingSpeak `field6`, với 1 là còn nước, 0 là hết nước và `null` là thiếu dữ liệu. Job ThingSpeak chạy lần đầu sau khoảng 5 giây, rồi mặc định chờ 30 giây sau khi lần chạy trước kết thúc. Job thêm mẫu mới theo `entry_id`. Các giá trị `waterStatus` còn thiếu ở bản ghi cũ được giữ nguyên.

## Triển khai

1. Chuẩn bị Java 21 và Docker Compose. Sao chép [`.env.example`](../.env.example) thành `.env` ở thư mục gốc của repo, cùng cấp với `docker-compose.yml`. Lưu file dưới dạng UTF-8 và giữ cú pháp `KEY=value` như mẫu để Compose và Spring Boot dùng chung. Điền `THINGSPEAK_CHANNEL_ID` và thêm `THINGSPEAK_READ_API_KEY` nếu channel riêng tư. Nếu đổi thông tin PostgreSQL, cập nhật đồng thời `DB_*` và `SPRING_DATASOURCE_*` cho khớp. Biến đã xuất trong terminal được ưu tiên hơn giá trị trong file.
2. Đặt `ESP32_BASE_URL` thành địa chỉ thật của ESP32 mà backend có thể truy cập. `http://192.168.1.100` là giá trị mẫu. Nếu firmware đặt `PUMP_API_KEY`, đặt `ESP32_API_KEY` cùng giá trị để backend gửi header `X-API-Key` đến ESP32. Giới hạn và thời gian nghỉ của backend phải khớp firmware. Mặc định là 900 giây chạy tối đa và 60 giây nghỉ. [Cấu hình firmware](../include/config.h) · [API ESP32](pump-api.md)
3. Khởi động PostgreSQL từ thư mục gốc bằng `docker compose up -d postgres`. Database mới tự chạy `01`, `02` và `03`. Với database đã có, chạy `02` nếu chưa áp dụng, rồi chạy `03` **trước khi sử dụng API xóa lịch**. Ví dụ dưới đây dùng user và database `smartgarden` từ file mẫu. Các file SQL đã được Compose gắn vào container.

   ```bash
   docker exec smartgarden-db psql -v ON_ERROR_STOP=1 -U smartgarden -d smartgarden -f /docker-entrypoint-initdb.d/02-schema.sql
   docker exec smartgarden-db psql -v ON_ERROR_STOP=1 -U smartgarden -d smartgarden -f /docker-entrypoint-initdb.d/03-preserve-watering-history.sql
   ```

   `03` giữ `scheduleId` cho các lần xóa từ lúc áp dụng migration. Các ID đã thành `null` do xóa trước đó cần dữ liệu gốc để khôi phục. [Migration 03](../db/init/03-preserve-watering-history.sql)
4. Vào `smart-garden-backend` và chạy `bash ./mvnw spring-boot:run` trên Bash hoặc `.\mvnw.cmd spring-boot:run` trên PowerShell. Maven chạy ứng dụng với thư mục làm việc là thư mục gốc của repo để Spring tìm thấy `.env`. Nếu chạy trực tiếp từ IDE hoặc bằng JAR, đặt thư mục làm việc là thư mục gốc. Backend kiểm tra schema khi khởi động. Kiểm tra triển khai bằng `GET /api/schedules`, `GET /api/pump/status` và `GET /api/sensor-readings/latest`. `deviceReachable: true` xác nhận backend đọc được trạng thái ESP32.
