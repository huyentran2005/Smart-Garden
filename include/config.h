#ifndef CONFIG_H
#define CONFIG_H

// OLED
#define SCREEN_HEIGHT 64
#define SCREEN_WIDTH 128
#define OLED_SCL 22
#define OLED_SDA 21
#define OLED_ADDRESS 0x3C
#define OLED_RESET -1

//  DHT11
#define DHT11_PIN 4
#define DHTTYPE DHT11

// BH1750
#define BH1750_SCL 22
#define BH1750_SDA 21
#define BH1750_ADDRESS 0x23

// Cảm biến độ ẩm đất
#define SOIL_PIN 32
#define SOIL_WET_VALUE 1400
#define SOIL_DRY_VALUE 3200


// Máy bơm nước
#define RELAY_PIN 26 
#define FLOAT_PIN 27
#define RELAY_ON_LEVEL HIGH
#define RELAY_OFF_LEVEL LOW
#define FLOAT_WATER_AVAILABLE_LEVEL HIGH
#define FLOAT_DEBOUNCE_TIME 1000UL
// Legacy dashboard thresholds; automatic watering uses SOIL_* rules below.
#define PUMP_ON_SOIL_PERCENT 30.0f
#define PUMP_OFF_SOIL_PERCENT 45.0f
#define PUMP_MAX_RUN_TIME 900000UL  // 15 phút, mức trần an toàn; phải khớp PUMP_MAX_RUN_SECONDS của backend
#define PUMP_COOLDOWN_TIME 20000UL
#define PUMP_CONTROL_INTERVAL 1000UL

// Rulebase tưới tự động (xem docs/irrigation-rules.md)
// TODO: đo lưu lượng bơm thật (bơm vào cốc đong 30 s, lấy ml / 30).
#define PUMP_FLOW_ML_PER_SEC 20.0f
// TODO: đặt đúng thể tích chậu (lít).
#define POT_VOLUME_L 10.0f
#define IRRIGATION_REFERENCE_POT_L 10.0f   // lượng nước cơ bản tính cho chậu 10 L

// Ngưỡng độ ẩm đất (%), chỉnh lại sau khi hiệu chuẩn SOIL_WET_VALUE / SOIL_DRY_VALUE.
#define SOIL_CRITICAL_PERCENT 30.0f   // dưới ngưỡng: rất khô, tưới mức C
#define SOIL_DRY_PERCENT 45.0f        // dưới ngưỡng: khô, tưới mức B
#define SOIL_TARGET_PERCENT 65.0f     // từ ngưỡng: đủ ẩm, dừng tưới
#define SOIL_WET_PERCENT 75.0f        // từ ngưỡng: quá ướt
#define SOIL_RAW_MARGIN 300           // raw ngoài [WET - margin, DRY + margin] là cảm biến lỗi

// Lượng nước cơ bản mỗi lần tưới (ml, chậu 10 L).
#define IRRIGATION_BASE_LIGHT_ML 150.0f      // mức A: hơi khô, trời nóng hoặc nắng
#define IRRIGATION_BASE_DRY_ML 300.0f        // mức B: khô
#define IRRIGATION_BASE_CRITICAL_ML 500.0f   // mức C: rất khô
#define IRRIGATION_HOT_TEMP 30.0f            // °C, điều kiện "nóng" của luật R8
#define IRRIGATION_BRIGHT_LUX 40000.0f       // lux, điều kiện "nắng" của luật R8
#define IRRIGATION_FACTOR_MIN 0.5f
#define IRRIGATION_FACTOR_MAX 1.8f

// Giới hạn an toàn và cách chia xung.
#define IRRIGATION_DAILY_MAX_ML 3000.0f          // tối đa mỗi ngày
#define IRRIGATION_PULSE_MAX_ML 150.0f           // mỗi xung bơm tối đa
#define IRRIGATION_MIN_PULSE_ML 10.0f            // xung nhỏ hơn thì bỏ qua
#define IRRIGATION_SOAK_TIME 60000UL             // chờ ngấm giữa 2 xung
#define IRRIGATION_SESSION_INTERVAL 0UL          // không chờ giữa 2 phiên tưới
#define IRRIGATION_NO_RESPONSE_ML 300.0f         // đã tưới từng này mà...
#define IRRIGATION_NO_RESPONSE_DELTA 3.0f        // ...ẩm đất tăng ít hơn thì báo lỗi

// Giờ ban đêm (luật R10), lấy giờ qua NTP.
#define NIGHT_START_HOUR 18
#define NIGHT_END_HOUR 6
#define TIMEZONE_OFFSET_SEC 25200   // GMT+7
#define NTP_SERVER "pool.ntp.org"


// MQTT cloud và hàng đợi ngoại tuyến
#define OFFLINE_FILE "/offline.csv"
#define TEMP_FILE "/offline.tmp"
#define BACKUP_FILE "/offline.bak"
#define MAX_OFFLINE_FILE_SIZE 65536U
#define SAMPLE_INTERVAL 20000UL
#define SEND_INTERVAL 15000UL
#define RETRY_INTERVAL 5000UL
#define QUEUE_CHECK_INTERVAL 1000UL



#endif
