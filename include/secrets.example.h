#ifndef SECRETS_H
#define SECRETS_H

// Tùy chọn cho bản build cũ hoặc môi trường dev. Firmware mới có thể build
// mà không có secrets.h và nhận cấu hình MQTT qua trang cài Wi-Fi.
#define MQTT_SERVER "192.168.1.10"
#define MQTT_PORT 1883
#define MQTT_USERNAME ""
#define MQTT_PASSWORD ""

#endif
