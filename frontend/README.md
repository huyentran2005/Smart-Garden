# Giao diện web Smart Garden

HTML, CSS, JavaScript thuần và một máy chủ Node.js nhỏ.
Cần **Node.js 18 trở lên**. Không cần `npm install`.

## Chạy thử, không cần backend và phần cứng

```bash
cd frontend
npm run demo
```

Mở http://localhost:5173 và đăng nhập `demo@example.com` / `demo12345` (có sẵn 3 khu, 4 ESP32), hoặc đăng ký email mới để thấy trạng thái trống.
Mọi số liệu là giả lập (`mock.js`, `mock-scope.js`) và mất khi tắt demo.

## Chạy thật

1. Chạy PostgreSQL, HiveMQ và backend theo `smart-garden-backend/README.md`. Nên đặt `SMART_GARDEN_JWT_SECRET` (base64, ít nhất 32 byte) trong `.env` của backend, nếu không mỗi lần backend khởi động lại token cũ mất hiệu lực và web đưa bạn về trang đăng nhập.
2. Trong thư mục `frontend`, chạy `npm start`.
3. Mở http://localhost:5173, đăng ký, thêm ESP32 (đúng mã đã cài trên board), tạo khu rồi gán ESP32. Với bản deploy có bật cấp MQTT, mục **Cấp tài khoản cho ESP32 mới** tạo ID và cấu hình MQTT để dán vào trang cài Wi-Fi của board.

Web chỉ gọi backend (mặc định `http://localhost:8081`, đổi bằng `.env`). Token đăng nhập (JWT, sống 1 giờ) lưu trong trình duyệt và được máy chủ web chuyển nguyên cho backend.
Hết hạn thì web tự về trang đăng nhập.

## Luồng sử dụng và API

Đăng ký → đăng nhập → thêm ESP32 → tạo khu → gán ESP32 cho khu → xem số đo, điều khiển bơm, đặt lịch.

| Trang | Nội dung | API |
| --- | --- | --- |
| Đăng nhập | Email + mật khẩu 8–72 ký tự | `POST /api/auth/register`, `/login` |
| Thiết bị | Thêm ESP32, xem trạng thái | `GET`/`POST /api/devices` |
| Khu vườn | Cảnh 3D, thêm khu, gán ESP32, bơm | `/api/gardens`, `PUT /api/gardens/{id}/device`, `/api/gardens/{id}/pump/*`, `/commands/{id}` |
| Tổng quan | Gom số đo, cảnh báo, lượt tưới tiếp theo của mọi khu | `GET /api/gardens` |
| Lịch tưới | Theo khu đang chọn | `/api/gardens/{id}/schedules/*` |
| Thống kê | Theo ESP32 của khu đang chọn | `/api/devices/{deviceId}/statistics/*` |
| Thông báo | Gom của mọi ESP32 đã gán khu | `/api/devices/{deviceId}/notifications/*` |
| Thời tiết | Hiện tại, 24 giờ, 3 ngày | `/api/weather/forecast` |

`GET /api/gardens` trả luôn số đo mới nhất, trạng thái bơm và lượt tưới tiếp theo của từng khu, nên web chỉ cần một yêu cầu mỗi 10 giây.

Lệnh bơm trả 202 kèm `commandId`; web hỏi `GET /api/gardens/{id}/commands/{commandId}` đến khi `state` là một trạng thái cuối
(`ACCEPTED`, `REJECTED`, `EXPIRED`, `TIMEOUT_UNKNOWN`, `INTERRUPTED_UNKNOWN`, `SUPERSEDED`), tối đa khoảng 40 giây.

## Những điều backend chưa hỗ trợ (web xử lý tạm)

- **Loại cây**: backend không có trường này, web nhớ theo tài khoản trong trình duyệt. Đổi trình duyệt là mất.
- **Đổi tên, xóa khu** và **đổi, xóa thiết bị**: chưa có API nên web không có nút. Khu đã gán ESP32 không đổi được ESP32 (`GARDEN_ALREADY_HAS_DEVICE`).
- **Gia hạn token**: chưa có, hết 1 giờ phải đăng nhập lại.
- Thông báo không kèm mã thiết bị, web tự gắn theo ESP32 đã hỏi.
- `docs/backend-api.md` còn ghi "chưa có đăng nhập, chưa có API theo thiết bị", đã cũ so với code.
- Các API cũ `/api/pump/*`, `/api/schedules`... dùng thiết bị mặc định nên web không gọi.

## Thông báo trên máy

Vào trang Thông báo, bấm "Bật thông báo" và cho phép khi trình duyệt hỏi.
Web hỏi thông báo chưa đọc của các ESP32 mỗi 15 giây và đẩy thông báo mới lên máy.

- Trang web phải còn mở. Muốn nhận khi đã đóng trang cần backend hỗ trợ Web Push, hiện chưa có.
- Chỉ chạy trên `http://localhost` hoặc `https`.
- Backend không tạo thêm thông báo cùng loại khi thông báo cũ chưa đọc.

## Kiểm thử

```bash
npm test
```

`test/contract.test.js` đối chiếu web với controller, DTO, enum, `application.yaml` và `config.h` (cần để thư mục `frontend` trong repo gốc).
Nếu nhóm đổi `PUMP_MAX_RUN_SECONDS` hoặc ngưỡng đất, cần sửa `LIMITS` trong
`public/js/logic.js` và các con số trong `public/index.html`.
