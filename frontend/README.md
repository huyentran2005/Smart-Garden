# Giao diện web Smart Garden

HTML, CSS, JavaScript thuần và một máy chủ Node.js nhỏ.
Cần **Node.js 18 trở lên**. Không cần `npm install`.

## Chạy thử, không cần backend và phần cứng

```bash
cd frontend
npm run demo
```

Mở http://localhost:5173. Mọi số liệu đều là giả lập (xem `mock.js`).
Trên trang không có dấu hiệu phân biệt, hãy nhìn cửa sổ lệnh để biết đang chạy chế độ nào.

## Chạy thật

1. Cấu hình, chạy PostgreSQL và backend theo `docs/backend-api.md`, mục "Triển khai".
   Điền `ESP32_BASE_URL` và `ESP32_API_KEY` cho backend.
2. Trong thư mục `frontend`, chạy `npm start`.
3. Mở http://localhost:5173.

Web chỉ gọi backend. Địa chỉ và khóa của ESP32 khai báo ở backend, không khai báo ở web.
Nếu backend không chạy ở `http://localhost:8081`, tạo `.env` từ `.env.example`.

Web và backend chưa có đăng nhập. Đặt `HOST=0.0.0.0` thì ai cùng mạng cũng
điều khiển được bơm, chỉ dùng trong mạng tin cậy.

## Các trang

| Trang | Nội dung | API |
| --- | --- | --- |
| Tổng quan | Số đo, bình nước, điều khiển bơm, cảnh báo | `/api/sensor-readings/latest`, `/api/pump/*` |
| Khu vườn | Mô phỏng 3D, nút + thêm khu, chọn cây và ESP32 | `/api/devices/{deviceId}/sensor-readings/latest` (backend chưa có) |
| Lịch tưới | Thêm, sửa, xóa, bật tắt, bỏ qua lượt | `/api/schedules` |
| Thống kê | Biểu đồ cảm biến, lịch sử tưới | `/api/statistics/*` |
| Thời tiết | Hiện tại, 24 giờ, 3 ngày | `/api/weather/forecast` |
| Thông báo | Xem, đánh dấu đã đọc | `/api/notifications` |

## Thông báo trên máy

Vào trang Thông báo, bấm "Bật thông báo" và cho phép khi trình duyệt hỏi.
Web hỏi `/api/notifications?unreadOnly=true` mỗi 15 giây và đẩy thông báo mới lên máy.

- Trang web phải còn mở. Muốn nhận khi đã đóng trang cần backend hỗ trợ Web Push, hiện chưa có.
- Chỉ chạy trên `http://localhost` hoặc `https`. Mở bằng địa chỉ IP qua `http` thì không dùng được.
- Backend không tạo thêm thông báo cùng loại khi thông báo cũ chưa đọc.

## Kiểm thử

```bash
npm test
```

`test/contract.test.js` đối chiếu web với controller, DTO, `application.yaml` và `config.h`.
Nếu nhóm đổi `PUMP_MAX_RUN_SECONDS` hoặc ngưỡng đất, cần sửa `LIMITS` trong
`public/js/logic.js` và các con số trong `public/index.html`.

## Đăng nhập, thiết bị, khu vườn (bản giả lập)

Luồng: đăng ký, đăng nhập, **Thiết bị** (thêm ESP32 bằng mã), **Khu vườn** (bấm + để gán khu với ESP32).
Tài khoản, thiết bị và khu vườn đang lưu trong trình duyệt (`public/js/accounts.js`), mật khẩu băm SHA-256.
Đây chỉ là bản giả lập để làm giao diện, **không an toàn** như đăng nhập thật. Backend cần làm: `docs/yeu-cau-backend-khu-vuon.md`.

## Khu vườn 3D

Trang Khu vườn vẽ bằng CSS 3D, không cần thư viện. Bấm **+** để thêm khu: nhập tên, chọn loại cây
và chọn một ESP32 đã thêm ở trang Thiết bị. Số đo của khu lấy từ
`GET /api/devices/{deviceId}/sensor-readings/latest` mỗi 10 giây.

- API số đo theo thiết bị có trong `docs/multi-device.md` nhưng backend chưa viết.
- Chế độ `npm run demo` có sẵn 3 thiết bị giả để thử.

## Tổng quan và bơm theo từng khu

- **Tổng quan** gom số liệu của tất cả khu: số khu cần tưới, đang bơm, hết nước, mất kết nối, cảnh báo và một thẻ cho mỗi khu. Bấm thẻ để mở khu đó.
- **Khu vườn**: trong bảng chi tiết của mỗi khu có nút Bật bơm, Tắt bơm, Bật tưới tự động. Lệnh chỉ gửi tới ESP32 của khu đang chọn, nên các khu không bật chung với nhau.
- Lệnh đi qua `POST /api/devices/{id}/pump/on|off|auto` (trả 202), rồi web hỏi `GET /api/devices/{id}/commands/{commandId}` đến khi ESP32 trả lời (tối đa 30 giây). Kết quả bị từ chối (hết nước, đang nghỉ, bơm đang chạy...) hiển thị bằng tiếng Việt.
- Backend chưa có các API này (xem `docs/multi-device.md` mục 10). Cấu trúc phản hồi lệnh `{ status: PENDING | ACCEPTED | REJECTED | TIMEOUT, code }` là do frontend giả định, cần thống nhất với backend.
- Các API bơm cũ `/api/pump/*` vẫn còn trong server.js nhưng giao diện không dùng nữa.
