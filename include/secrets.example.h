#ifndef SECRETS_H
#define SECRETS_H

// Sao chép tệp này thành secrets.h rồi điền thông tin đăng nhập riêng.
// Wi-Fi được nhập trên http://192.168.4.1 qua mạng SmartGarden-XX:XX.
// Không cần khai báo SSID/mật khẩu Wi-Fi trong firmware.

// #define MQTT_SERVER "192.168.1.10" // IP may tinh chay Docker, khong dung localhost
// #define MQTT_PORT 1883
// // MQTT client ID là sg-<deviceId>, nhập Device ID trong trang thiết lập Wi-Fi.
// #define MQTT_USERNAME ""
// #define MQTT_PASSWORD ""
// Topic tự tạo từ Device ID: smartgarden/<deviceId>/telemetry.
#define MQTT_SERVER "smartgarden.ap.vn"
#define MQTT_PORT 1883
#define MQTT_USERNAME "vuon-01"
#define MQTT_PASSWORD "changeme"

#endif
