# Giao diện web Smart Garden

HTML, CSS, JavaScript thuần và một máy chủ Node.js nhỏ.
Cần **Node.js 18 trở lên**. Không cần `npm install`.

## Chạy thử, không cần phần cứng

```bash
cd frontend
npm run demo
```

Mở http://localhost:5173. Dữ liệu và máy bơm đều là giả lập.
Trên trang không có dấu hiệu phân biệt, hãy nhìn cửa sổ lệnh để biết đang chạy chế độ nào.

## Chạy với hệ thống thật

Các lệnh dưới đây chạy từ thư mục `Smart-Garden-main`.

### 1. Cơ sở dữ liệu và backend

`application.yaml` và `docker-compose.yml` lấy cấu hình từ biến môi trường
(tệp `env.sh` của nhóm không nằm trong dự án). Nếu đã có `env.sh`, hãy dùng nó.
Nếu chưa, đặt các biến sau, thay giá trị trong dấu `<>`:

```bash
export DB_NAME=smartgarden DB_USER=smartgarden DB_PASSWORD=<mật-khẩu> DB_PORT=5432
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:$DB_PORT/$DB_NAME
export SPRING_DATASOURCE_USERNAME=$DB_USER
export SPRING_DATASOURCE_PASSWORD=$DB_PASSWORD
export THINGSPEAK_CHANNEL_ID=<mã-kênh>
export THINGSPEAK_READ_API_KEY=<khóa-đọc>   # bỏ qua nếu kênh công khai

docker compose up -d
cd smart-garden-backend && ./mvnw spring-boot:run
```

Trên Windows, chạy các lệnh trên trong Git Bash.

Kiểm tra backend: mở http://localhost:8081/api/sensor-readings/latest.
Lỗi 404 nghĩa là cơ sở dữ liệu chưa có số đo.

### 2. ESP32

Tạo `include/secrets.h` từ `include/secrets.example.h`, nạp firmware,
rồi xem địa chỉ IP trên Serial Monitor.

### 3. Web

1. Trong thư mục `frontend`, sao chép `.env.example` thành `.env`.
2. Điền `ESP32_URL` và `PUMP_API_KEY` (giống trong `secrets.h`).
3. Chạy `npm start` và mở http://localhost:5173.

Dùng `npm start`, không dùng `npm run demo`: chế độ thử chỉ hiện số giả lập.
Máy chạy web phải cùng mạng với ESP32.

### Xem trên điện thoại

Đặt `HOST=0.0.0.0` trong `.env`, khởi động lại, rồi mở `http://<IP-máy-tính>:5173`.
Web chưa có đăng nhập: ai trong cùng mạng cũng điều khiển được bơm.
Chỉ dùng trong mạng tin cậy, không mở ra Internet.

## Chức năng

- Độ ẩm đất kèm ngưỡng bật/tắt bơm, nhiệt độ, độ ẩm không khí, ánh sáng
- Bật, tắt bơm và bật lại tưới tự động; trạng thái bình nước
- Cảnh báo: hết nước, số đo cũ, mất kết nối, đất khô khi tự động đang tạm dừng
- Giao diện cho điện thoại, tông màu sáng

## Nguồn của từng thông tin trên web

| Thông tin | Đường đi |
| --- | --- |
| Độ ẩm đất, nhiệt độ, độ ẩm không khí, ánh sáng, thời điểm đo | ESP32 → ThingSpeak → backend → web |
| Trạng thái bơm, chế độ, bình nước | ESP32 → web |
| Ngưỡng 30% / 45%, bơm 30 giây, nghỉ 60 giây | `include/config.h` |

## API sử dụng

| API | Nguồn | Tình trạng |
| --- | --- | --- |
| `GET /api/sensor-readings/latest` | Backend | Đã có |
| `GET /api/pump`, `POST /api/pump/{on,off,auto}` | ESP32 | Đã có |

`server.js` chuyển tiếp các API này nên không phải cấu hình CORS, và khóa bơm
không lộ ra trình duyệt.

## Cấu trúc

| Tệp | Nội dung |
| --- | --- |
| `server.js` | Phục vụ giao diện, chuyển tiếp API |
| `mock.js` | Dữ liệu giả lập |
| `public/index.html`, `public/styles.css` | Bố cục và giao diện |
| `public/js/app.js` | Cập nhật màn hình, nút bấm |
| `public/js/api.js` | Gọi API |
| `public/js/logic.js` | Ngưỡng, cảnh báo, xử lý dữ liệu |

Nếu đổi ngưỡng trong `include/config.h`, hãy sửa `LIMITS` trong `logic.js`
và các con số tương ứng trong `index.html`.

## Kiểm thử

```bash
npm test
```
