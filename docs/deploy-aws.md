# Chạy thử cấu hình AWS tại local

Chạy các lệnh từ thư mục gốc trong Git Bash. Compose production dùng project `smartgarden-prod`, database riêng và cổng riêng. Luồng dev tiếp tục dùng `docker-compose.yml`.

1. Sao chép `.env.prod.example` thành `.env.prod`. Tạo thư mục `deploy/mqtt-config`. Chép `deploy/hivemq/extension-config.xml` thành `deploy/mqtt-config/config.xml` và `deploy/hivemq/credentials.example.xml` thành `deploy/mqtt-config/credentials.xml`. Git bỏ qua file env và thư mục cấu hình riêng.
2. Điền `PROD_DB_PASSWORD` và `PROD_MQTT_PASSWORD` bằng mật khẩu ngẫu nhiên riêng. Sinh `PROD_JWT_SECRET` bằng `openssl rand -base64 32`. Các biến có tiền tố `PROD_` tránh trùng với biến đã export từ `env.sh`. Dùng bộ giá trị mới khi deploy lên EC2.
3. Thêm tài khoản Spring Boot vào phần `<users>` của `credentials.xml` theo mẫu dưới đây. Tên và mật khẩu khớp `PROD_MQTT_USERNAME` và `PROD_MQTT_PASSWORD` trong `.env.prod`. Để bật cấp tài khoản từ dashboard, điền `MQTT_DEVICE_HOST` và `MQTT_DEVICE_PORT` bằng địa chỉ và cổng mà ESP32 sẽ dùng. Khi biến host để trống, vẫn có thể đăng ký Device ID của board đã có tài khoản.

   ```xml
   <user>
       <name>smartgarden-backend</name>
       <password>THAY_BANG_MAT_KHAU_MQTT</password>
       <roles><id>backend</id></roles>
   </user>
   ```

4. Build và chạy stack.

   ```bash
   docker compose --env-file .env.prod -f docker-compose.prod.yml config --quiet
   docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build
   docker compose --env-file .env.prod -f docker-compose.prod.yml ps -a
   ```

   `db-migrate` phải thoát với mã `0`. Spring Boot chỉ khởi động sau khi migration thành công. Khi cần chạy riêng migration, dùng `docker compose --env-file .env.prod -f docker-compose.prod.yml run --rm db-migrate`.

5. Mở `http://127.0.0.1:8180`, đăng ký và đăng nhập. MQTT thử nghiệm nghe tại `127.0.0.1:18883`. Dùng hai tài khoản thiết bị để kiểm tra giới hạn topic, rồi xác nhận dashboard hiển thị telemetry và kết quả lệnh bơm từ ACK. Dùng `docker compose --env-file .env.prod -f docker-compose.prod.yml logs backend hivemq db-migrate` khi cần chẩn đoán.

Caddy và HiveMQ mặc định chỉ công bố cổng trên loopback để chạy thử. PostgreSQL, Spring Boot và Node.js dùng mạng nội bộ của Compose. Khi thử với board thật trên LAN, đặt `MQTT_BIND` và `MQTT_DEVICE_HOST` thành IP LAN của máy, rồi đặt `MQTT_DEVICE_PORT` bằng `MQTT_PUBLIC_PORT`. Trong dashboard, mở **Thiết bị → Cấp tài khoản cho ESP32 mới**, sao chép cấu hình rồi dán vào trang cài Wi-Fi của board. [Hướng dẫn cấu hình ESP32](wifi-setup.md)

`credentials.xml` chứa mật khẩu dạng rõ theo cấu hình File RBAC hiện tại. Backend là tiến trình ghi file. HiveMQ đọc thư mục với quyền chỉ đọc và kiểm tra bản cập nhật mỗi 60 giây. Khi cấp lại mật khẩu, board cần kết nối lại với mật khẩu mới. Việc đổi mật khẩu áp dụng cho lần bắt tay MQTT tiếp theo. MQTT cổng `1883` truyền mật khẩu và bản tin dạng rõ.

Luồng dev dùng PostgreSQL và HiveMQ từ Compose gốc. Nếu chuẩn bị biến bằng `source ./env.sh`, kiểm tra JDBC URL trong script chứa `?currentSchema=smartgarden_mqtt` vì biến môi trường ưu tiên hơn giá trị trong `.env`.

## Cấu hình cổng khi lên EC2

Đặt `WEB_BIND=0.0.0.0`, `WEB_HTTP_PORT=80`, `WEB_HTTPS_PORT=443` và `SITE_ADDRESS=smartgarden.ap.vn` khi DNS đã trỏ về EC2. Caddy dùng chứng chỉ tự động cho hostname này. Đặt `MQTT_BIND=0.0.0.0` và `MQTT_PUBLIC_PORT=1883` sau khi xác nhận broker từ chối kết nối ẩn danh, mật khẩu sai và truy cập topic của thiết bị khác.

Trên EC2 đã có tài khoản backend hoặc board, chuyển **file đang dùng** sang thư mục mới một lần trước khi chạy Compose cập nhật. Ví dụ dưới đây áp dụng nếu file cũ là `deploy/hivemq/credentials.xml`. Nếu dùng `MQTT_CREDENTIALS_FILE` với đường dẫn khác, lấy file ở đường dẫn đó.

```bash
sudo install -d -o 10001 -g 10001 -m 2750 deploy/mqtt-config
sudo install -o 10001 -g 10001 -m 0640 deploy/hivemq/extension-config.xml deploy/mqtt-config/config.xml
if ! sudo test -e deploy/mqtt-config/credentials.xml; then
  sudo install -o 10001 -g 10001 -m 0640 deploy/hivemq/credentials.xml deploy/mqtt-config/credentials.xml
fi
```

Với EC2 mới, chuẩn bị file tài khoản theo bước 3 rồi cấp quyền tương tự cho thư mục và hai file. Backend dùng UID/GID `10001`. HiveMQ có quyền đọc qua GID `10001`. Đặt `MQTT_DEVICE_HOST=smartgarden.ap.vn` và `MQTT_DEVICE_PORT=1883` trong `.env.prod` nếu muốn bật cấp tài khoản từ dashboard. Sau khi xác nhận file mới chứa các tài khoản đang dùng, chạy `docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build`.

Đặt quy tắc quản trị EC2 qua AWS Systems Manager Session Manager trong giai đoạn hạ tầng. Giữ cổng SSH `22` đóng.
