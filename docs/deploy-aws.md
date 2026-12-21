# Chạy thử cấu hình AWS tại local

Chạy các lệnh từ thư mục gốc trong Git Bash. Compose production dùng project `smartgarden-prod`, database riêng và cổng riêng. Luồng dev tiếp tục dùng `docker-compose.yml`.

1. Sao chép `.env.prod.example` thành `.env.prod` và `deploy/hivemq/credentials.example.xml` thành `deploy/hivemq/credentials.xml`. Git bỏ qua hai file vừa tạo.
2. Điền `PROD_DB_PASSWORD` và `PROD_MQTT_PASSWORD` bằng mật khẩu ngẫu nhiên riêng. Sinh `PROD_JWT_SECRET` bằng `openssl rand -base64 32`. Các biến có tiền tố `PROD_` tránh trùng với biến đã export từ `env.sh`. Dùng bộ giá trị mới khi deploy lên EC2.
3. Thêm người dùng vào phần `<users>` của `credentials.xml` theo mẫu dưới đây. Dùng role `backend` cho Spring Boot, với tên và mật khẩu khớp `PROD_MQTT_USERNAME` và `PROD_MQTT_PASSWORD` trong `.env.prod`. Với mỗi ESP32, thêm một người dùng role `device`, tên trùng Device ID và mật khẩu riêng. Dành riêng tên tài khoản backend để dùng cho Spring Boot. Nếu nhập mật khẩu có ký tự đặc biệt của XML, dùng ký tự thay thế XML tương ứng. Mật khẩu sinh bằng Base64 có thể điền trực tiếp.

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

Caddy và HiveMQ mặc định chỉ công bố cổng trên loopback để chạy thử. PostgreSQL, Spring Boot và Node.js dùng mạng nội bộ của Compose. Khi thử với board thật trên LAN, đặt `MQTT_BIND` thành IP LAN của máy, rồi dùng cùng IP và `MQTT_PUBLIC_PORT` trong `include/secrets.h`. Cấp đúng tài khoản theo Device ID trước khi nạp lại board.

`credentials.xml` chứa mật khẩu ở dạng rõ theo cấu hình File RBAC hiện tại. Trên Linux, giới hạn quyền đọc của file này và cấp quyền cho HiveMQ (UID `10000` trong image hiện tại). Sau khi sửa danh sách người dùng, kết nối lại client để áp dụng quyền mới. MQTT cổng `1883` truyền mật khẩu và bản tin dạng rõ.

Luồng dev dùng PostgreSQL và HiveMQ từ Compose gốc. Nếu chuẩn bị biến bằng `source ./env.sh`, kiểm tra JDBC URL trong script chứa `?currentSchema=smartgarden_mqtt` vì biến môi trường ưu tiên hơn giá trị trong `.env`.

## Cấu hình cổng khi lên EC2

Đặt `WEB_BIND=0.0.0.0`, `WEB_HTTP_PORT=80`, `WEB_HTTPS_PORT=443` và `SITE_ADDRESS=smartgarden.ap.vn` khi DNS đã trỏ về EC2. Caddy dùng chứng chỉ tự động cho hostname này. Đặt `MQTT_BIND=0.0.0.0` và `MQTT_PUBLIC_PORT=1883` sau khi xác nhận broker từ chối kết nối ẩn danh, mật khẩu sai và truy cập topic của thiết bị khác.

Đặt quy tắc quản trị EC2 qua AWS Systems Manager Session Manager trong giai đoạn hạ tầng. Giữ cổng SSH `22` đóng.
