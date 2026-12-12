# Backend cần bổ sung cho Smart Garden (tài khoản, thiết bị, khu vườn)

Frontend đã làm xong giao diện và đang dùng **dữ liệu giả lập lưu trong trình duyệt** cho tài khoản, thiết bị và khu vườn.
Phần giả lập nằm trong một file `frontend/public/js/accounts.js`. Khi backend có API, thay phần ruột file này bằng các lệnh `fetch`.

Luồng giao diện: đăng ký, đăng nhập, thêm ESP32, thêm khu vườn, gán khu với ESP32.

## 1. Tài khoản (chưa có trong `multi-device.md`)
- `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/logout` với `{ username, password }`.
- Lưu mật khẩu đã băm (BCrypt). Tên đăng nhập 3–30 ký tự `[A-Za-z0-9_.-]`, mật khẩu tối thiểu 6 ký tự (frontend đang kiểm như vậy).
- Mọi API còn lại phải yêu cầu đăng nhập và chỉ trả dữ liệu của chủ tài khoản.

## 2. Thiết bị: theo `multi-device.md` mục 2 và 10
Frontend dùng đúng quy tắc Device ID của firmware: 1–32 ký tự `[A-Za-z0-9_-]`, phân biệt hoa thường.
- `POST /api/devices` với `{ "deviceId": "vuon-01", "displayName": "Vườn ban công" }`
- `GET /api/devices` trả danh sách. Frontend đang lưu mỗi thiết bị dạng `{ id, name }`, khi nối API chỉ cần đổi tên trường (`deviceId`, `displayName`).
- Cần thêm đổi tên (`PATCH`) và xóa (`DELETE`). Không cho xóa khi đang gán cho một khu.
- `GET /api/devices/{id}/sensor-readings/latest`: frontend đã gọi API này mỗi 10 giây cho từng khu (`recordedAt`, `temperature`, `airHumidity`, `soil`, `light`, `pumpStatus`, `waterStatus`). Không có số đo: `404`.

## 3. Khu vườn (chưa có trong `multi-device.md`)
- `GET/POST /api/zones`, `PUT/DELETE /api/zones/{id}` với `{ id, name, plant, deviceId }`.
- `plant` là một trong `rau-muong`, `xa-lach`, `ca-chua`, `ot`, `hoa-hong`. Tối đa 9 khu mỗi tài khoản.

## 4. Bơm theo thiết bị (frontend đã làm, theo `multi-device.md` mục 10)
Frontend gọi các API sau, mỗi khu chỉ điều khiển ESP32 của nó:
- `GET /api/devices/{id}/pump/status` trả `{ online, pump, water, mode, stopReason, remainingSeconds }` (đúng các trường của status MQTT).
- `POST /api/devices/{id}/pump/on` (body `{ durationSeconds }` từ 1 đến 900, có thể bỏ), `/pump/off`, `/pump/auto`. Trả `202` kèm `{ commandId }`. Thiết bị mất kết nối: `409` kèm `detail` tiếng Việt, không báo đã bật.
- `GET /api/devices/{id}/commands/{commandId}` trả `{ status, code }`. **Frontend giả định** `status` là `PENDING`, `ACCEPTED`, `REJECTED` hoặc `TIMEOUT`, và `code` là mã ACK của firmware (`WATER_EMPTY`, `COOLING_DOWN`, `PUMP_ALREADY_RUNNING`...). Cần thống nhất lại khi backend viết.
- Web hỏi kết quả mỗi giây, tối đa 30 giây, rồi làm mới trạng thái thiết bị.

Trang Tổng quan chỉ đọc dữ liệu của các khu qua `sensor-readings/latest` và `pump/status`, 10 giây một lần.

## 5. Việc frontend CHƯA làm
- WebSocket (`command.ack`, `device.status`, `device.telemetry`). Hiện web hỏi định kỳ.
- Lịch tưới, thống kê, thông báo theo từng thiết bị (vẫn dùng API cũ không phân biệt thiết bị).

## 6. Lưu ý
- Thư mục gốc zip có file `.env` thật (mật khẩu). Không commit file này, thêm `.env` vào `.gitignore`.
