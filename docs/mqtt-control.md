# Giao thức MQTT của firmware Smart Garden

Nhập Device ID trong trang thiết lập Wi-Fi. Mỗi ESP32 phải dùng một ID riêng.
Địa chỉ broker, cổng và tài khoản được cấu hình qua [trang cài Wi-Fi](wifi-setup.md).
Nếu có `include/secrets.h`, firmware dùng file này cho cấu hình ban đầu trước khi
lưu MQTT vào NVS. MQTT client ID
là `sg-<deviceId>`. Việc nhận lệnh không phụ thuộc DHT11, BH1750 hoặc OLED
có khởi tạo thành công hay không.

## Topic

| Topic | Chiều gửi | Retain | Nội dung |
| --- | --- | --- | --- |
| `smartgarden/{id}/telemetry` | ESP32 → broker | Không | Cảm biến, bơm, nước như firmware trước |
| `smartgarden/{id}/commands` | Backend → ESP32 | **Không** | Lệnh điều khiển |
| `smartgarden/{id}/acks` | ESP32 → broker | Không | Kết quả xử lý lệnh |
| `smartgarden/{id}/status` | ESP32 → broker | Có | Trạng thái hiện tại và online/offline |

ESP32 subscribe `commands` với QoS 1 sau mỗi lần kết nối MQTT. Backend nên
publish lệnh QoS 1, retain=false và đăng ký `acks` trước khi gửi lệnh.
PubSubClient gửi telemetry, ACK và status với QoS 0; nếu không nhận ACK,
gửi lại **cùng commandId**, không tạo ID mới cho mỗi lần thử lại.

## Lệnh

Payload JSON tối đa 512 byte. `commandId` bắt buộc, dài 1–64 ký tự, gồm
chữ ASCII, số, `.`, `_`, `-`. Mỗi thao tác mới phải có commandId mới.

```json
{
  "commandId": "run-123",
  "action": "pump_on",
  "durationSeconds": 60,
  "expiresAt": "2026-12-12T10:01:00Z"
}
```

**Ví dụ thời gian trên chỉ minh họa.** Backend phải tạo `expiresAt` trong
tương lai tại lúc gửi, nên cho khoảng 30–60 giây để lệnh được thực hiện.

| Action | Hành vi |
| --- | --- |
| `pump_on` | Bật thủ công. `durationSeconds` là số nguyên 1–900; bỏ qua hoặc null mặc định 900 giây. Khi bơm đang chạy, từ chối lệnh bật mới để không kéo dài thời lượng. |
| `pump_off` | Tắt bơm và giữ chế độ `manual_off`, không tự bật theo độ ẩm đất. |
| `pump_auto` | Trở lại rulebase tự động và mở khóa lỗi R4. Nếu đang chạy, giữ thời hạn hiện tại của xung hoặc lệnh thủ công. Xem [luật tưới](irrigation-rules.md). |

`pump_on` và `pump_auto` **bắt buộc có expiresAt** vì có thể làm bơm chạy.
Chấp nhận chuỗi UTC chính xác `YYYY-MM-DDTHH:mm:ssZ` hoặc số nguyên Unix
seconds. Không nhận chuỗi có milliseconds hoặc offset khác `Z`.
`pump_off` có thể bỏ expiresAt để luôn tắt được khi chưa có giờ mạng.
Nếu có expiresAt, mọi action đều được kiểm tra hạn.

ESP32 đồng bộ giờ qua SNTP (`pool.ntp.org`, `time.nist.gov`). Khi chưa có
giờ hợp lệ, lệnh có expiresAt bị từ chối với `CLOCK_NOT_READY`; sau khi giờ
đã sẵn sàng, gửi lại lệnh còn hạn. Nếu mạng nội bộ không có Internet,
cần thay địa chỉ máy chủ SNTP trong `cloud.cpp` bằng máy chủ giờ truy cập được.

## ACK

```json
{
  "deviceId": "vuon-01",
  "commandId": "run-123",
  "accepted": true,
  "code": "OK",
  "message": "pump started",
  "duplicate": false,
  "pump": true,
  "water": true,
  "mode": "manual_on"
}
```

ACK xác nhận xử lý lệnh, không xác nhận đã hoàn tất lượt tưới. Trạng thái
trong ACK là trạng thái hiện tại lúc trả lời. Khi JSON hoặc commandId không
hợp lệ, commandId trong ACK là null.

Các mã: `OK`, `INVALID_COMMAND`, `INVALID_DURATION`, `CLOCK_NOT_READY`,
`EXPIRED`, `WATER_EMPTY`, `COOLING_DOWN`, `PUMP_ALREADY_RUNNING`, `DEVICE_ERROR`,
`STORAGE_ERROR`, `INTERRUPTED`.

## Chống chạy lại lệnh

ESP32 lưu **16 lệnh hợp lệ gần nhất** trong NVS, gắn với cả Device ID và
commandId. Khi nhận ID đã xử lý, gửi lại kết quả cũ với `duplicate=true`,
không tác động bơm và không khởi động lại bộ đếm thời lượng. Cả lệnh được
chấp nhận và lệnh bị từ chối bởi điều kiện bơm đều được ghi nhận.

Trước khi tác động bơm, ESP32 ghi dấu lệnh vào flash. Nếu reset giữa bước ghi
dấu và ghi kết quả, lần gửi lại nhận `INTERRUPTED` thay vì chạy lại. Khi
không ghi flash được, từ chối lệnh bật/tự động bằng `STORAGE_ERROR`; lệnh
tắt vẫn được thực hiện vì có thể lặp an toàn.

Đây là lịch sử giới hạn, không phải bảo đảm exactly-once vô thời hạn.
Lệnh bị đẩy khỏi lịch sử vẫn được bảo vệ bởi expiresAt. Backend phải không
retain lệnh và không tái sử dụng commandId cho thao tác khác.

## Status và an toàn

```json
{
  "online": true,
  "deviceId": "vuon-01",
  "pump": false,
  "water": true,
  "mode": "manual_off",
  "stopReason": "DURATION_REACHED",
  "remainingSeconds": 0
}
```

Gửi retained status khi kết nối MQTT, sau mỗi lệnh và khi trạng thái thay
đổi (bao gồm số giây còn lại), kiểm tra mỗi 250 ms; heartbeat tối đa 30 giây
khi trạng thái không đổi. Lần publish lỗi sẽ được thử lại. `remainingSeconds`
là thời gian còn lại theo giới hạn chạy của ESP32, không phải hạn của lệnh.

Last Will là `{"online":false}`, QoS 1, retained trên cùng topic. Broker chỉ
phát Will sau khi phát hiện kết nối mất; offline không có nghĩa bơm đã tắt.
ESP32 tiếp tục tính thời lượng và kiểm tra an toàn khi mất Wi-Fi/MQTT.

`stopReason`: `BOOT`, `NONE` (đang chạy), `MANUAL_OFF`, `WATER_EMPTY`,
`DURATION_REACHED`, `MAX_RUN_TIME`, `SOIL_TARGET_REACHED`,
`SOIL_SENSOR_FAULT`, `SOIL_NO_RESPONSE`, `DEVICE_ERROR`.
Rulebase thêm mode `automatic_locked` khi đất không phản hồi sau tưới;
`pump_auto` mở khóa sau khi đã kiểm tra cảm biến và đường nước.

Giữ debounce phao nước 1 giây, thời gian nghỉ 60 giây và giới hạn chạy
15 phút. Chế độ tưới tự động vẫn chạy độc lập với backend. Status không
đi qua hàng đợi telemetry cũ để tránh phát lại trạng thái bơm lỗi thời.

Không có HTTP API điều khiển bơm. Wi-Fi/Device ID vẫn được thiết lập qua
web server của ESP32. Firmware không tự đăng ký thiết bị với backend hoặc
cấu hình quyền topic trên broker; cần broker xác thực và giới hạn quyền
để chỉ backend được publish commands của thiết bị tương ứng.

## Kiểm tra

Build: `pio run`.

Test logic trên máy tính (PowerShell, cần g++ và thư viện đã được PlatformIO tải):

```powershell
g++ -std=c++17 -Wall -Wextra -Werror -Itest/native/support -Iinclude -I.pio/libdeps/esp32doit-devkit-v1/ArduinoJson/src src/pump_control.cpp src/irrigation/irrigation_rules.cpp src/mqtt_command.cpp src/command_history.cpp test/native/test_mqtt_pump.cpp -o .pio/mqtt-pump-tests.exe
& .pio/mqtt-pump-tests.exe
```

Kiểm tra trên board với broker: nhận retained status; gửi lệnh tắt; lệnh sai
JSON/ID/thời lượng; lệnh hết hạn; lệnh bật có thời hạn hợp lệ; gửi lại cùng
commandId; thử bật khi bơm đang chạy, hết nước hoặc đang nghỉ. Ngắt Wi-Fi
trong khi tưới để xác nhận ESP32 tự dừng; kết nối lại để xác nhận subscribe,
status và telemetry. Kiểm tra reset không chạy lại lệnh cùng ID. Các HTTP
route cũ trả 404, trang Wi-Fi vẫn mở được khi AP cấu hình hoạt động.
