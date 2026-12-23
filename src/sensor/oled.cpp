#include "config.h"
#include "oled.h"

static Adafruit_SH1106G display(
    SCREEN_WIDTH,
    SCREEN_HEIGHT,
    &Wire,
    OLED_RESET
);

bool oled_init(){
    // Khởi tạo OLED qua I2C, xóa bộ đệm và đặt màu hiển thị chữ.
    if(!display.begin(OLED_ADDRESS, true)){
        Serial.println("[OLED] Initialization failed!");
        return false;
    }

    display.clearDisplay();
    display.setTextColor(SH110X_WHITE);
    display.display();
    return true;
}

void oled_show(){
    // Gửi nội dung bộ đệm hình ảnh ra màn hình OLED.
    display.display();
}

void oled_clear(){
    // Xóa bộ đệm; cần gọi hàm hiển thị để cập nhật màn hình thực tế.
    display.clearDisplay();
}

void print_info(float soiMoisture, float temp, float air, float light){
    // Vẽ các số đo cảm biến vào bộ đệm rồi cập nhật màn hình OLED.
    display.clearDisplay();
    display.setTextSize(1);
    display.setTextColor(SH110X_WHITE);
    
    display.setTextSize(1);
    display.setCursor(25, 0);
    display.println("SMART GARDEN");

    display.setCursor(0, 16);
    display.printf("Soil: %.1f%%", soiMoisture);

    display.setCursor(0,28);
    display.printf("Temp: %.1f C", temp);

    display.setCursor(0,40);
    display.printf("Air: %.1f%%", air);

    display.setCursor(0,52);
    display.printf("Light: %.0f lux", light);

    display.display();
}
