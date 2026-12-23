#include "config.h"
#include "water_pump.h"

static int floatRawLevel = HIGH;
static int floatStableLevel = HIGH;
static unsigned long floatLastChangedAt = 0;

void initWaterPump(){
    // Chuẩn bị relay ở mức tắt, cấu hình chân phao và đọc trạng thái nước ban đầu.
    digitalWrite(RELAY_PIN, RELAY_OFF_LEVEL);
    pinMode(RELAY_PIN, OUTPUT);
    pinMode(FLOAT_PIN, INPUT_PULLUP);

    floatRawLevel = digitalRead(FLOAT_PIN);
    floatStableLevel = floatRawLevel;
    floatLastChangedAt = millis();

    Serial.printf(
        "Float switch initialized: pin=%d, water=%s.\n",
        floatStableLevel,
        floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL ? "available" : "empty"
    );
}


bool isWaterAvailable(){
    // Đọc phao và chỉ công nhận thay đổi khi tín hiệu ổn định đủ thời gian chống rung.
    const int currentLevel = digitalRead(FLOAT_PIN);

    if(currentLevel != floatRawLevel){
        floatRawLevel = currentLevel;
        floatLastChangedAt = millis();
    }

    if(floatRawLevel != floatStableLevel &&
       millis() - floatLastChangedAt >= FLOAT_DEBOUNCE_TIME){
        floatStableLevel = floatRawLevel;
        Serial.printf(
            "Float switch changed: pin=%d, water=%s.\n",
            floatStableLevel,
            floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL
                ? "available"
                : "empty"
        );
    }

    return floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL;
}

void turnOnPump(){
    // Kiểm tra còn nước trước khi xuất mức bật ra chân relay.
    if(!isWaterAvailable()){
        turnOffPump();
        return;
    }
    digitalWrite(RELAY_PIN, RELAY_ON_LEVEL);
    Serial.println("Pump turned on!");
}


void turnOffPump(){
    // Xuất mức tắt ra chân relay và ghi thông báo lên Serial.
    digitalWrite(RELAY_PIN, RELAY_OFF_LEVEL);
    Serial.println("Pump turned off!");
}

bool isPumpRunning(){
    // Đọc mức điều khiển relay; không xác nhận bơm thực tế có quay hay nước có chảy.
    return digitalRead(RELAY_PIN) == RELAY_ON_LEVEL;
}
