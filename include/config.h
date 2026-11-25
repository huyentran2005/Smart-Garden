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
#define PUMP_ON_SOIL_PERCENT 30.0f
#define PUMP_OFF_SOIL_PERCENT 45.0f
#define PUMP_MAX_RUN_TIME 900000UL  // 15 phút, mức trần an toàn; phải khớp PUMP_MAX_RUN_SECONDS của backend
#define PUMP_COOLDOWN_TIME 60000UL
#define PUMP_CONTROL_INTERVAL 1000UL


// ThingSpeak và hàng đợi ngoại tuyến
#define OFFLINE_FILE "/offline.csv"
#define TEMP_FILE "/offline.tmp"
#define BACKUP_FILE "/offline.bak"
#define MAX_OFFLINE_FILE_SIZE 65536U
#define SAMPLE_INTERVAL 20000UL
#define SEND_INTERVAL 15000UL
#define RETRY_INTERVAL 5000UL
#define QUEUE_CHECK_INTERVAL 1000UL



#endif
