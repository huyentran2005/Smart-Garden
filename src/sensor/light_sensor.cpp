#include "config.h"
#include "light_sensor.h"
#include <Wire.h>

static BH1750 lightMeter;

bool bh1750_init(){
    // Khởi tạo BH1750 qua I2C ở chế độ đo liên tục với độ phân giải cao.
    if(!lightMeter.begin(
        BH1750::CONTINUOUS_HIGH_RES_MODE,
        BH1750_ADDRESS,
        &Wire
    )){
        Serial.println("[BH1750] Initialization failed!");
        return false;
    }

    return true;
}

float bh1750_read(){
    // Đọc ánh sáng theo lux; trả về -1 nếu chưa sẵn sàng hoặc đọc lỗi.
    if(!lightMeter.measurementReady()) return -1.0f;

    float lux = lightMeter.readLightLevel();

    if(lux < 0){
        Serial.println("[BH1750] Read failed!");
        return -1.0f;
    }

    return lux;
}
