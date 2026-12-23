#include "config.h"
#include "soil_sensor.h"

void soil_init(){
    // Cấu hình chân cảm biến đất và đặt độ phân giải ADC là 12 bit.
    pinMode(SOIL_PIN, INPUT);
    analogReadResolution(12);
}


int soil_read_raw(){
    // Đọc giá trị ADC trực tiếp từ chân cảm biến đất.
    return analogRead(SOIL_PIN);
}

float soil_percent_from_raw(int raw){
    // Đổi raw theo mốc khô và ướt thành phần trăm, giới hạn trong 0–100%.
    float percent = (SOIL_DRY_VALUE - raw) * 100.0f / (SOIL_DRY_VALUE - SOIL_WET_VALUE);
    return constrain(percent, 0.0f, 100.0f);
}

float soil_read_percent(){
    // Đọc raw hiện tại rồi quy đổi sang phần trăm độ ẩm đất.
    return soil_percent_from_raw(soil_read_raw());
}

bool soil_raw_is_valid(int raw){
    // Kiểm tra raw có nằm trong khoảng hợp lệ được cấu hình hay không.
    return raw >= SOIL_RAW_MIN && raw <= SOIL_RAW_MAX;
}
