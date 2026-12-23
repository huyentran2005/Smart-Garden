#include <Arduino.h>
#include "dht11.h"
#include "light_sensor.h"
#include "oled.h"
#include "soil_sensor.h"
#include "config.h"
#include "water_pump.h"
#include "cloud.h"
#include "pump_control.h"
#include <Wire.h>
#include <time.h>

static unsigned long lastSample = 0;
static bool lightReady = false;
static bool displayReady = false;

void setup() {
    // Khởi tạo cảm biến, bơm, OLED, Wi-Fi và MQTT một lần khi ESP32 khởi động.
    Serial.begin(115200);

    Wire.begin(OLED_SDA, OLED_SCL);
    dht_init();
    soil_init();
    pump_control_init();
    lightReady = bh1750_init();
    displayReady = oled_init();

    wifi_init();
    cloud_init();
}

void loop() {
    // Lặp xử lý bơm và kết nối; đến kỳ thì đọc, hiển thị và gửi hoặc lưu số đo.
    pump_control_update();
    wifi_update();
    cloud_update();
    if (millis() - lastSample >= SAMPLE_INTERVAL) {
        lastSample = millis();

        float temperature = NAN;
        float airHumidity = NAN;
        const bool dhtReady = dht_read(temperature, airHumidity);
        const int soilRaw = soil_read_raw();
        const float soilMoisture = soil_percent_from_raw(soilRaw);
        const float light = lightReady ? bh1750_read() : -1.0f;

        pump_control_sample(dhtReady ? temperature : NAN,
                            dhtReady ? airHumidity : NAN, light, time(nullptr));

        const bool pumpRunning = isPumpRunning();
        const bool waterAvailable = isWaterAvailable();

        Serial.printf(
            "Status - Soil: %.1f%%, raw: %d, soilValid: %s, water: %s, pump: %s.\n",
            soilMoisture,
            soilRaw,
            soil_raw_is_valid(soilRaw) ? "true" : "false",
            waterAvailable ? "available" : "empty",
            pumpRunning ? "on" : "off"
        );

        if (displayReady) {
            print_info(
                soilMoisture,
                temperature,
                airHumidity,
                light
            );
        }

        if (!dhtReady || light < 0.0f) {
            Serial.println("Sensor sample invalid; cloud upload skipped.");
            return;
        }

        SensorData data = {
            temperature,
            airHumidity,
            soilMoisture,
            light,
            pumpRunning,
            waterAvailable
        };

        Serial.printf("POT_SAMPLE,%.2f,%.2f,%.2f,%.2f\n",
                      soilMoisture, temperature, airHumidity, light);

        if (cloud_has_pending() || !mqtt_send(data)) {
            if (!cloud_save_offline(data)) {
                Serial.println("Failed to save sensor sample offline.");
            }
        }
    }
}
