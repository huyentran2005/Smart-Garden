# Kiến trúc nhiều ESP32

Tài liệu này mô tả cách mở rộng Smart Garden để nhiều ESP32 gửi dữ liệu về cùng
một backend và lưu riêng theo từng thiết bị.

## Kiến trúc tổng thể

```text
ESP32-01 ─┐
ESP32-02 ─┼─ MQTT HiveMQ ── Backend ── PostgreSQL ── Frontend
ESP32-03 ─┘
```

Mỗi ESP32 vẫn tự đọc cảm biến và điều khiển máy bơm. Backend chỉ tiếp nhận,
lưu trữ và cung cấp dữ liệu cho frontend. Không nên cho ESP32 kết nối trực tiếp
đến PostgreSQL.

## Định danh thiết bị và đăng ký frontend

ESP32 không tự biết ID do người dùng đặt trên frontend. Vì vậy không nên để
frontend tự sinh một ID ngẫu nhiên mà ESP32 không biết. Cách đơn giản nhất là
ESP32 tự lấy MAC của mình rồi tạo `deviceId` ổn định:

```cpp
String mac = WiFi.macAddress();
mac.replace(":", "");
String deviceId = "ESP32-" + mac;
```

Ví dụ:

```text
MAC:      A4:F0:0F:65:8C:48
deviceId: ESP32-A4F00F658C48
```

Khi khởi động, ESP32 nên in MAC và `deviceId` ra Serial Monitor hoặc hiển thị
trong trang cấu hình/QR. Người dùng mở frontend, chọn **Thêm ESP32**, rồi nhập
hoặc quét `deviceId`. Backend lưu thiết bị và liên kết thiết bị đó với tài
khoản hoặc chậu cây.

Tên người dùng đặt nên lưu riêng với ID phần cứng:

```text
device_id:    ESP32-A4F00F658C48
display_name: Chậu ban công
```

Không nên đổi `deviceId` gốc vì nó được tạo từ MAC của phần cứng.

Mỗi ESP32 cũng phải dùng MQTT client ID riêng. Có thể dùng chính `deviceId` làm
MQTT client ID để broker không ngắt kết nối một thiết bị khi thiết bị khác
đăng nhập.

## MQTT topic và payload

Thiết bị gửi dữ liệu lên topic riêng theo mẫu:

```text
smartgarden/{deviceId}/telemetry
```

Ví dụ:

```text
smartgarden/esp32-garden-01/telemetry
smartgarden/esp32-garden-02/telemetry
```

Backend subscribe wildcard:

```text
smartgarden/+/telemetry
```

Payload đề xuất:

```json
{
  "deviceId": "esp32-garden-01",
  "temperature": 30.2,
  "humidity": 65.0,
  "soil": 42.5,
  "light": 12000,
  "pump": false,
  "waterAvailable": true,
  "recordedAt": "2026-11-30T10:20:00Z"
}
```

`deviceId` trong payload phải khớp với ID trong topic. Backend nên kiểm tra
điều này trước khi lưu dữ liệu. ESP32 tự biết `deviceId` vì đã tạo nó từ MAC,
không cần người dùng nạp lại ID sau khi đăng ký frontend.

<<<<<<< HEAD

## API backend

=======

## API backend

> > > > > > > d3e1e1686b01188129ce349fd98ba1dad6040252
> > > > > > > API phải lọc theo thiết bị thay vì chỉ lấy bản ghi mới nhất của toàn hệ thống:

```text
GET /api/devices
GET /api/devices/{deviceId}/sensor-readings/latest
GET /api/devices/{deviceId}/sensor-readings/history
```

Frontend hiển thị danh sách thiết bị, cho phép chọn chậu/ESP32 rồi gọi API với
`deviceId` tương ứng.

## Điều khiển máy bơm hiện tại

Logic rulebase vẫn chạy độc lập trên từng ESP32. Mỗi thiết bị tự quyết định
khi nào tưới dựa trên cảm biến của chính nó.

Ở lớp backend, chỉ thêm `{deviceId}` vào endpoint hiện tại để xác định ESP32
đích:

| Method | Endpoint                            | Chức năng                                 |
| ------ | ----------------------------------- | ----------------------------------------- |
| `GET`  | `/api/devices/{deviceId}/pump`      | Đọc trạng thái bơm                        |
| `POST` | `/api/devices/{deviceId}/pump/on`   | Bật bơm thủ công                          |
| `POST` | `/api/devices/{deviceId}/pump/off`  | Tắt bơm và giữ chế độ thủ công            |
| `POST` | `/api/devices/{deviceId}/pump/auto` | Chuyển lại chế độ tự động và mở khóa tưới |

Ví dụ với `deviceId = ESP32-A4F00F658C48`:

```text
GET  /api/devices/ESP32-A4F00F658C48/pump
POST /api/devices/ESP32-A4F00F658C48/pump/on
POST /api/devices/ESP32-A4F00F658C48/pump/off
POST /api/devices/ESP32-A4F00F658C48/pump/auto
```

Backend lấy IP đã lưu của `deviceId`, sau đó gọi API tương ứng trên ESP32. API
phía ESP32 không đổi, vẫn giữ nguyên các endpoint hiện tại:

```text
GET  http://<esp32-ip>/api/pump
POST http://<esp32-ip>/api/pump/on
POST http://<esp32-ip>/api/pump/off
POST http://<esp32-ip>/api/pump/auto
```

Nếu `PUMP_API_KEY` được cấu hình trong `include/secrets.h`, request backend gửi
tới ESP32 phải có header:

```text
X-API-Key: <pump-api-key>
```

Backend phải chọn đúng IP của ESP32 theo `deviceId`, không được dùng chung IP
cố định cho nhiều thiết bị.
