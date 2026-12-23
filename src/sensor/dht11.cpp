#include "config.h"
#include "dht11.h"


static DHT dht(DHT11_PIN, DHTTYPE);

void dht_init(){
    // Khởi tạo DHT11 trên chân DATA đã cấu hình.
    dht.begin();
}

bool dht_read(float &temp, float &air){
    // Đọc nhiệt độ và độ ẩm không khí; báo thất bại nếu số đo là NaN.
    temp =  dht.readTemperature();
    air = dht.readHumidity();

    if(isnan(temp) || isnan(air)){
        Serial.println("[DHT11] Read failed!");
        return false;
    }
    return true;
}
