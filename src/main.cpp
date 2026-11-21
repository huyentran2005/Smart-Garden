#include <Arduino.h>
#include "dht11.h"
#include "light_sensor.h"
#include "oled.h"
#include "soil_sensor.h"
#include "config.h"
#include "water_pump.h"
#include "cloud.h"
#include "pump_api.h"
#include <Wire.h>

enum class PumpControlMode {
    Automatic,
    ManualOn,
    ManualOff
};

static unsigned long lastSample = 0;
static unsigned long lastPumpControl = 0;
static unsigned long pumpStartedAt = 0;
static unsigned long lastPumpStopAt = 0;
static bool lightReady = false;
static bool displayReady = false;
static bool pumpHasStopped = false;
static bool waterBlockedReported = false;
static bool cooldownReported = false;
static PumpControlMode pumpControlMode = PumpControlMode::Automatic;

static const char* getPumpControlMode(){
    switch(pumpControlMode){
        case PumpControlMode::ManualOn: return "manual_on";
        case PumpControlMode::ManualOff: return "manual_off";
        default: return "automatic";
    }
}

static void stopPump(){
    if(!isPumpRunning()) return;

    turnOffPump();
    lastPumpStopAt = millis();
    pumpHasStopped = true;
}

static PumpApiResult handlePumpApiCommand(PumpApiCommand command){
    if(command == PumpApiCommand::TurnOff){
        pumpControlMode = PumpControlMode::ManualOff;
        stopPump();
        Serial.println("Manual pump command: off.");
        return {true, "pump turned off"};
    }

    if(command == PumpApiCommand::Automatic){
        pumpControlMode = PumpControlMode::Automatic;
        Serial.println("Manual pump override cleared; automatic mode enabled.");
        return {true, "automatic mode enabled"};
    }

    if(!isWaterAvailable()){
        return {false, "water tank is empty"};
    }

    const bool cooldownFinished =
        !pumpHasStopped || millis() - lastPumpStopAt >= PUMP_COOLDOWN_TIME;
    if(!cooldownFinished){
        return {false, "pump is cooling down"};
    }

    pumpControlMode = PumpControlMode::ManualOn;
    if(!isPumpRunning()){
        turnOnPump();
        if(!isPumpRunning()){
            pumpControlMode = PumpControlMode::ManualOff;
            return {false, "pump could not be started"};
        }
        pumpStartedAt = millis();
    }

    Serial.println("Manual pump command: on.");
    return {true, "pump turned on"};
}

static void updatePumpSafety(){
    if(isPumpRunning() && !isWaterAvailable()){
        Serial.println("Pump stopped: water tank is empty.");
        stopPump();
        if(pumpControlMode == PumpControlMode::ManualOn){
            pumpControlMode = PumpControlMode::ManualOff;
        }
        return;
    }

    if(isPumpRunning() && millis() - pumpStartedAt >= PUMP_MAX_RUN_TIME){
        Serial.println("Pump stopped: maximum run time reached.");
        stopPump();
        if(pumpControlMode == PumpControlMode::ManualOn){
            pumpControlMode = PumpControlMode::ManualOff;
        }
    }
}

static void updateAutomaticWatering(float soilMoisture){
    if(!isWaterAvailable()){
        if(isPumpRunning()){
            Serial.println("Pump stopped: water tank is empty.");
            stopPump();
        }

        if(soilMoisture < PUMP_ON_SOIL_PERCENT && !waterBlockedReported){
            Serial.printf(
                "Watering blocked: water tank is empty (float pin: %d).\n",
                digitalRead(FLOAT_PIN)
            );
            waterBlockedReported = true;
        }
        return;
    }

    waterBlockedReported = false;

    if(soilMoisture >= PUMP_OFF_SOIL_PERCENT){
        stopPump();
        cooldownReported = false;
        return;
    }

    const bool cooldownFinished =
        !pumpHasStopped || millis() - lastPumpStopAt >= PUMP_COOLDOWN_TIME;

    if(soilMoisture < PUMP_ON_SOIL_PERCENT && !isPumpRunning()){
        if(!cooldownFinished){
            if(!cooldownReported){
                const unsigned long remaining =
                    PUMP_COOLDOWN_TIME - (millis() - lastPumpStopAt);
                Serial.printf("Watering blocked: pump cooldown (%lu seconds remaining).\n",
                              (remaining + 999UL) / 1000UL);
                cooldownReported = true;
            }
            return;
        }

        cooldownReported = false;
        turnOnPump();
        if(isPumpRunning()){
            pumpStartedAt = millis();
            Serial.printf("Automatic watering started at %.1f%% soil moisture.\n",
                          soilMoisture);
        }
    }
}

void setup() {
    Serial.begin(115200);

    Wire.begin(OLED_SDA, OLED_SCL);
    dht_init();
    soil_init();
    initWaterPump();
    lightReady = bh1750_init();
    displayReady = oled_init();

    wifi_init();
    cloud_init();
    pump_api_init(handlePumpApiCommand, getPumpControlMode);
}

void loop() {
    updatePumpSafety();
    cloud_update();
    pump_api_update();

    if(pumpControlMode == PumpControlMode::Automatic &&
       millis() - lastPumpControl >= PUMP_CONTROL_INTERVAL){
        lastPumpControl = millis();
        updateAutomaticWatering(soil_read_percent());
    }

    if (millis() - lastSample >= SAMPLE_INTERVAL) {
        lastSample = millis();

        float temperature = NAN;
        float airHumidity = NAN;
        const bool dhtReady = dht_read(temperature, airHumidity);
        const float soilMoisture = soil_read_percent();
        const float light = lightReady ? bh1750_read() : -1.0f;

        const bool pumpRunning = isPumpRunning();
        const bool waterAvailable = isWaterAvailable();

        Serial.printf(
            "Status - Soil: %.1f%%, water: %s, pump: %s.\n",
            soilMoisture,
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

        if (cloud_has_pending() || !mqtt_send(data)) {
            if (!cloud_save_offline(data)) {
                Serial.println("Failed to save sensor sample offline.");
            }
        }
    }
}
