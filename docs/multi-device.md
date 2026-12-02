# Kết nối nhiều ESP32 với backend

Mỗi khu đất gắn với một ESP32 của cùng tài khoản. Backend nhận số đo qua MQTT,
lưu vào PostgreSQL và gửi lệnh điều khiển bơm qua HTTP trong mạng LAN.

## Định danh và nhận thiết bị

- `hardwareId` là `ESP32-` cộng 12 ký tự hex viết hoa của MAC, bỏ dấu hai chấm.
  Ví dụ `A4:F0:0F:65:8C:48` thành `ESP32-A4F00F658C48`.
- Dùng cùng ID làm MQTT client ID. Trong payload MQTT, trường chứa ID này tên là `deviceId`.
- Mã nhận thiết bị là 8 ký tự hex đầu của HMAC-SHA256. Khóa là chuỗi UTF-8
  `CLAIM_SECRET` dùng chung với backend, thông điệp là `hardwareId` theo đúng dạng trên.
  Ví dụ, nếu bốn byte đầu của digest là `a4 f0 0f 65` thì mã hiển thị là `A4F00F65`.
  Người dùng nhập mã cùng `hardwareId` để nhận ESP32.
- `deviceId` trong API tạo khu là ID số mà `GET /api/devices` trả về.

## MQTT

ESP32 gửi lên `smartgarden/{hardwareId}/telemetry`. Backend mặc định
subscribe `smartgarden/+/telemetry`.

```json
{
  "deviceId": "ESP32-A4F00F658C48",
  "ip": "192.168.1.100",
  "temperature": 30.2,
  "airHumidity": 65.0,
  "soil": 42.5,
  "light": 12000,
  "pump": false,
  "water": true
}
```

- `deviceId` phải khớp với ID trong topic. `ip` là địa chỉ IPv4 riêng trong LAN
  của ESP32, thuộc một trong các dải `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`.
- Các số đo là JSON number. `pump` và `water` là JSON boolean.
- Telemetry hợp lệ tạo hoặc cập nhật thiết bị, gồm IP và thời điểm liên lạc gần nhất.
  Backend chỉ lưu số đo sau khi tài khoản đã nhận thiết bị. `recordedAt` trong API
  là giờ backend nhận MQTT, kể cả mẫu được gửi từ hàng đợi của ESP32.
- Thiết bị online khi thời điểm liên lạc gần nhất nằm trong `DEVICE_ONLINE_SECONDS`
  (mặc định 120 giây). Broker của bản demo cho phép xuất bản MQTT ẩn danh, vì vậy
  chỉ chạy trong mạng tin cậy.

## Điều khiển bơm

Frontend gửi JWT và `zoneId` qua query string hoặc JSON body tùy endpoint.
Backend dùng IP gần nhất của thiết bị gắn với khu và gọi `GET /api/pump` hoặc `POST /api/pump/{on,off,auto}` trên ESP32. Nếu
firmware cấu hình `PUMP_API_KEY`, backend gửi giá trị `ESP32_API_KEY` qua
header `X-API-Key`. Giới hạn thời lượng và thời gian nghỉ cần khớp giữa hai bên.
[API backend](backend-api.md) · [API ESP32](pump-api.md)
