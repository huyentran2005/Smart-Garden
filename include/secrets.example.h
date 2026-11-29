#ifndef SECRETS_H
#define SECRETS_H

// Sao chép tệp này thành secrets.h rồi điền thông tin đăng nhập riêng.
#define WIFI_SSID "ten-wifi-2.4GHz"
#define WIFI_PASSWORD "mat-khau-wifi"

#define MQTT_SERVER "192.168.1.10" // IP may tinh chay Docker, khong dung localhost
#define MQTT_PORT 1883
#define MQTT_CLIENT_ID "smart-garden-esp32"
#define MQTT_USERNAME ""
#define MQTT_PASSWORD ""
#define MQTT_TOPIC "smartgarden/esp32-01/telemetry"

// Tùy chọn: khóa bảo vệ API điều khiển bơm. Để trống sẽ tắt xác thực.
#define PUMP_API_KEY "thay-bang-mot-khoa-bi-mat-dai"

#endif
