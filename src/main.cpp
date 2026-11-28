#include <Arduino.h>
#include "dht11.h"
#include "light_sensor.h"
#include "oled.h"
#include "soil_sensor.h"
#include "config.h"
#include "water_pump.h"
#include "cloud.h"
#include "pump_api.h"
#include "irrigation_rules.h"
#include <Wire.h>
#include <time.h>

enum class PumpControlMode {
    Automatic,
    ManualOn,
    ManualOff
};

// One automatic irrigation session: the rule base picks a total volume, and
// the pump delivers it in pulses with a soak pause between pulses.
struct IrrigationSession {
    bool active;
    IrrigationRule rule;
    float targetMl;
    float deliveredMl;
    float soilAtStart;
    unsigned long pulseDurationMs;
    unsigned long soakStartedAt;
};

static unsigned long lastSample = 0;
static unsigned long lastPumpControl = 0;
static unsigned long pumpStartedAt = 0;
static float soilAtPumpStart = 0;
static unsigned long lastPumpStopAt = 0;
static bool lightReady = false;
static bool displayReady = false;
static bool pumpHasStopped = false;
static PumpControlMode pumpControlMode = PumpControlMode::Automatic;

// Latest weather readings from the sampling loop, used by the rule base.
static bool firstSampleDone = false;
static float latestTemperature = NAN;
static float latestAirHumidity = NAN;
static float latestLight = -1.0f;

static IrrigationSession session = {};
static bool sessionHasRun = false;
static unsigned long lastSessionEndAt = 0;
// Set by rule R4 (soil did not respond). Cleared by POST /api/pump/auto.
static bool irrigationLocked = false;
static bool ruleReported = false;
static IrrigationRule lastReportedRule = IrrigationRule::Adequate;

static float waterUsedTodayMl = 0;
static int usageDay = -1;
static unsigned long usageWindowStartedAt = 0;

static const char* getPumpControlMode(){
    switch(pumpControlMode){
        case PumpControlMode::ManualOn: return "manual_on";
        case PumpControlMode::ManualOff: return "manual_off";
        default: return irrigationLocked ? "automatic_locked" : "automatic";
    }
}

// Returns false until NTP has set the clock.
static bool getLocalTimeNow(struct tm& now){
    const time_t seconds = time(nullptr);
    if(seconds < 1700000000) return false;
    localtime_r(&seconds, &now);
    return true;
}

static bool isNightTime(){
    struct tm now;
    if(!getLocalTimeNow(now)) return false;
    return now.tm_hour >= NIGHT_START_HOUR || now.tm_hour < NIGHT_END_HOUR;
}

// Resets the daily water counter at local midnight. Without NTP, it falls back
// to a rolling 24 h window since boot.
static void updateDailyUsage(){
    struct tm now;
    if(getLocalTimeNow(now)){
        const int day = (now.tm_year + 1900) * 1000 + now.tm_yday;
        if(usageDay != -1 && day != usageDay){
            Serial.printf("New day: %.0f ml of water used yesterday.\n", waterUsedTodayMl);
            waterUsedTodayMl = 0;
        }
        usageDay = day;
        return;
    }

    if(usageDay == -1 && millis() - usageWindowStartedAt >= 86400000UL){
        usageWindowStartedAt = millis();
        waterUsedTodayMl = 0;
    }
}

static bool startPump(float soilNow){
    if(isPumpRunning()) return true;

    turnOnPump();
    if(!isPumpRunning()) return false;
    pumpStartedAt = millis();
    soilAtPumpStart = soilNow;
    return true;
}

static void stopPump(){
    if(!isPumpRunning()) return;

    turnOffPump();
    lastPumpStopAt = millis();
    pumpHasStopped = true;

    const unsigned long runTimeMs = lastPumpStopAt - pumpStartedAt;
    const float deliveredMl = irrigation_volume_ml(runTimeMs);
    waterUsedTodayMl += deliveredMl;
    if(session.active){
        session.deliveredMl += deliveredMl;
        session.soakStartedAt = lastPumpStopAt;
    }

    Serial.printf("IRRIGATION_EVENT,%lu,%.2f,%.2f\n",
                  runTimeMs, soilAtPumpStart, soil_read_percent());
    Serial.printf("Pump delivered about %.0f ml (%.0f ml today).\n",
                  deliveredMl, waterUsedTodayMl);
}

static void endSession(const char* reason, bool stopPumpNow = true){
    if(!session.active) return;

    if(stopPumpNow) stopPump();
    session.active = false;
    sessionHasRun = true;
    lastSessionEndAt = millis();
    Serial.printf("Irrigation session ended: %s (%.0f of %.0f ml delivered).\n",
                  reason, session.deliveredMl, session.targetMl);
}

static bool startPulse(float pulseMl, float soilNow){
    if(!startPump(soilNow)) return false;

    session.pulseDurationMs = irrigation_pulse_duration_ms(pulseMl);
    Serial.printf("Irrigation pulse: %.0f ml (%lu ms) at %.1f%% soil moisture.\n",
                  pulseMl, session.pulseDurationMs, soilNow);
    return true;
}

static void startSession(const IrrigationDecision& decision, float soilNow){
    session = IrrigationSession{};
    session.active = true;
    session.rule = decision.rule;
    session.targetMl = decision.volumeMl;
    session.soilAtStart = soilNow;

    Serial.printf(
        "Irrigation session started: %s, %.0f ml (weather factor %.2f) at %.1f%% soil moisture.\n",
        irrigation_rule_name(decision.rule), decision.volumeMl, decision.factor, soilNow
    );

    const float pulseMl =
        irrigation_next_pulse_ml(session.targetMl, 0.0f, waterUsedTodayMl);
    if(pulseMl <= 0.0f || !startPulse(pulseMl, soilNow)){
        endSession("pump could not be started");
    }
}

// Stops the running pulse when its planned run time is over. Runs every loop
// so the pulse volume does not depend on PUMP_CONTROL_INTERVAL.
static void updatePulse(){
    if(session.active && isPumpRunning() &&
       millis() - pumpStartedAt >= session.pulseDurationMs){
        stopPump();
    }
}

static void continueSession(float soil, bool soilValid){
    if(isPumpRunning()) return;                                       // pulse running
    if(millis() - session.soakStartedAt < IRRIGATION_SOAK_TIME) return; // R5: soak

    if(!isWaterAvailable()){
        endSession("water tank is empty");
        return;
    }
    if(!soilValid){
        endSession("soil sensor fault");
        return;
    }
    if(soil >= SOIL_TARGET_PERCENT){
        endSession("target soil moisture reached");
        return;
    }
    if(irrigation_no_response(session.deliveredMl, session.soilAtStart, soil)){
        irrigationLocked = true;
        endSession("soil moisture did not rise, automatic watering locked; "
                   "check hose and soil sensor, then POST /api/pump/auto");
        return;
    }

    const float pulseMl =
        irrigation_next_pulse_ml(session.targetMl, session.deliveredMl, waterUsedTodayMl);
    if(pulseMl <= 0.0f){
        const bool dailyLimit =
            IRRIGATION_DAILY_MAX_ML - waterUsedTodayMl < IRRIGATION_MIN_PULSE_ML;
        endSession(dailyLimit ? "daily water limit reached" : "planned volume delivered");
        return;
    }
    if(!startPulse(pulseMl, soil)){
        endSession("pump could not be started");
    }
}

static void reportRule(const IrrigationDecision& decision){
    if(ruleReported && decision.rule == lastReportedRule) return;

    ruleReported = true;
    lastReportedRule = decision.rule;
    Serial.printf("Irrigation rule: %s.\n", irrigation_rule_name(decision.rule));
}

static void updateAutomaticWatering(){
    const int soilRaw = soil_read_raw();
    const bool soilValid = soil_raw_is_valid(soilRaw);
    const float soil = soil_percent_from_raw(soilRaw);

    if(session.active){
        continueSession(soil, soilValid);
        return;
    }

    if(irrigationLocked) return;
    // Wait for the first weather sample so the volume uses real readings.
    if(!firstSampleDone) return;
    if(sessionHasRun && millis() - lastSessionEndAt < IRRIGATION_SESSION_INTERVAL) return;

    IrrigationInputs inputs;
    inputs.soilPercent = soil;
    inputs.soilValid = soilValid;
    inputs.temperature = latestTemperature;
    inputs.airHumidity = latestAirHumidity;
    inputs.light = latestLight;
    inputs.waterAvailable = isWaterAvailable();
    inputs.isNight = isNightTime();
    inputs.usedTodayMl = waterUsedTodayMl;

    const IrrigationDecision decision = irrigation_evaluate(inputs);
    reportRule(decision);
    if(decision.water){
        startSession(decision, soil);
    }
}

static PumpApiResult handlePumpApiCommand(PumpApiCommand command){
    if(command == PumpApiCommand::TurnOff){
        pumpControlMode = PumpControlMode::ManualOff;
        endSession("manual override");
        stopPump();
        Serial.println("Manual pump command: off.");
        return {true, "pump turned off"};
    }

    if(command == PumpApiCommand::Automatic){
        pumpControlMode = PumpControlMode::Automatic;
        irrigationLocked = false;
        ruleReported = false;
        Serial.println("Manual pump override cleared; automatic mode enabled.");
        return {true, "automatic mode enabled"};
    }

    if(!isWaterAvailable()){
        return {false, "water tank is empty"};
    }

    const bool cooldownFinished =
        !pumpHasStopped || millis() - lastPumpStopAt >= PUMP_COOLDOWN_TIME;
    if(!cooldownFinished && !isPumpRunning()){
        return {false, "pump is cooling down"};
    }

    // Hand a running automatic pulse over to manual control.
    endSession("manual override", false);
    pumpControlMode = PumpControlMode::ManualOn;
    if(!startPump(soil_read_percent())){
        pumpControlMode = PumpControlMode::ManualOff;
        return {false, "pump could not be started"};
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

void setup() {
    Serial.begin(115200);

    Wire.begin(OLED_SDA, OLED_SCL);
    dht_init();
    soil_init();
    initWaterPump();
    lightReady = bh1750_init();
    displayReady = oled_init();

    wifi_init();
    configTime(TIMEZONE_OFFSET_SEC, 0, NTP_SERVER);
    usageWindowStartedAt = millis();
    cloud_init();
    pump_api_init(handlePumpApiCommand, getPumpControlMode);
}

void loop() {
    updatePumpSafety();
    updateDailyUsage();
    cloud_update();
    pump_api_update();

    if(pumpControlMode == PumpControlMode::Automatic){
        updatePulse();
        if(millis() - lastPumpControl >= PUMP_CONTROL_INTERVAL){
            lastPumpControl = millis();
            updateAutomaticWatering();
        }
    }

    if (millis() - lastSample >= SAMPLE_INTERVAL) {
        lastSample = millis();

        float temperature = NAN;
        float airHumidity = NAN;
        const bool dhtReady = dht_read(temperature, airHumidity);
        const float soilMoisture = soil_read_percent();
        const float light = lightReady ? bh1750_read() : -1.0f;

        latestTemperature = dhtReady ? temperature : NAN;
        latestAirHumidity = dhtReady ? airHumidity : NAN;
        latestLight = light;
        firstSampleDone = true;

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
        Serial.printf("POT_SAMPLE,%.2f,%.2f,%.2f,%.2f\n",
                      soilMoisture, temperature, airHumidity, light);

        if (cloud_has_pending() || !mqtt_send(data)) {
            if (!cloud_save_offline(data)) {
                Serial.println("Failed to save sensor sample offline.");
            }
        }
    }
}
