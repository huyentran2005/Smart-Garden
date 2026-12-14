#include "pump_control.h"
#include "mqtt_command.h"
#include "command_history.h"
#include "config.h"
#include "irrigation_rules.h"
#include <Arduino.h>
#include <Preferences.h>
#include <cassert>
#include <cstring>
#include <iostream>
#include <limits>

TestSerial Serial;
static unsigned long clockMs = 0;
static bool running = false;
static bool water = true;
static float soil = 50;
static bool soilValid = true;
static unsigned starts = 0;

unsigned long millis() { return clockMs; }
void initWaterPump() { running = false; }
void turnOnPump() { if(water) { running = true; ++starts; } }
void turnOffPump() { running = false; }
bool isPumpRunning() { return running; }
bool isWaterAvailable() { return water; }
float soil_read_percent() { return soil; }
int soil_read_raw() { return soilValid ? 2000 : 4095; }
bool soil_raw_is_valid(int raw) { return raw != 4095; }
float soil_percent_from_raw(int) { return soil; }

static void reset(){
    clockMs = 0;
    water = true;
    soil = 50;
    soilValid = true;
    starts = 0;
    pump_control_init();
}

static ParsedMqttCommand parse(const char* json, int64_t now = 1797033600LL){
    return parse_mqtt_command(json, std::strlen(json), now);
}

static void testProtocol(){
    const char* valid = R"({"commandId":"run-1","action":"pump_on","durationSeconds":60,"expiresAt":"2026-12-12T02:41:00Z"})";
    auto command = parse(valid);
    assert(command.valid && command.request.durationSeconds == 60);
    assert(!parse(valid, 0).valid);
    assert(std::strcmp(parse(valid, 0).error.code, "CLOCK_NOT_READY") == 0);
    assert(std::strcmp(parse(valid, 1797120000LL).error.code, "EXPIRED") == 0);
    assert(parse(R"({"commandId":"s","action":"pump_off"})", 0).valid);
    assert(!parse(R"({"commandId":"a","action":"pump_auto"})").valid);
    assert(parse(R"({"commandId":"a","action":"pump_auto","expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","durationSeconds":true,"expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","durationSeconds":1.5,"expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","durationSeconds":901,"expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","durationSeconds":0,"expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","durationSeconds":-1,"expiresAt":2000000000})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on"})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","expiresAt":"2026-02-30T00:00:00Z"})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_on","expiresAt":"2026-12-12T00:00:00+07:00"})").valid);
    assert(!parse(R"({"commandId":"x\u0000bad","action":"pump_off"})").valid);
    assert(!parse(R"({"commandId":"x","action":"pump_off\u0000bad"})").valid);
    assert(!parse(R"({"commandId":"x","action":"unknown"})").valid);
    assert(!parse("invalid json").valid);
    assert(!parse("[]").valid);
    assert(!parse(R"({"action":"pump_off"})").valid);
    const auto defaultDuration = parse(R"({"commandId":"x","action":"pump_on","expiresAt":2000000000})");
    assert(defaultDuration.valid && defaultDuration.request.durationSeconds == 900);
    std::cout << "PASS protocol validation, UTC expiry and clock readiness\n";
}

static void testPump(){
    reset();
    assert(pump_control_command({PumpCommand::TurnOn, 60}).accepted);
    clockMs = 30000;
    assert(!pump_control_command({PumpCommand::TurnOn, 60}).accepted);
    assert(pump_control_state().remainingSeconds == 30);
    clockMs = 59999;
    pump_control_update();
    assert(running);
    clockMs = 60000;
    pump_control_update();
    assert(!running && starts == 1);
    assert(std::strcmp(pump_control_state().stopReason, "DURATION_REACHED") == 0);
    assert(!pump_control_command({PumpCommand::TurnOn, 10}).accepted);
    clockMs += PUMP_COOLDOWN_TIME;
    assert(pump_control_command({PumpCommand::TurnOn, 10}).accepted);
    water = false;
    pump_control_update();
    assert(!running);
    assert(std::strcmp(pump_control_state().stopReason, "WATER_EMPTY") == 0);
    assert(!pump_control_command({PumpCommand::TurnOn, 10}).accepted);
    assert(pump_control_command({PumpCommand::TurnOff, 0}).accepted);

    reset();
    soil = 20;
    clockMs = 1000;
    pump_control_update();
    assert(!running); // Never water before the first environment sample.
    pump_control_sample(22, 65, 20000, 0);
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    assert(pump_control_state().remainingSeconds == 8); // 150 ml at 20 ml/s.
    clockMs += irrigation_pulse_duration_ms(IRRIGATION_PULSE_MAX_ML);
    pump_control_update();
    assert(!running);
    clockMs += IRRIGATION_SOAK_TIME - 1;
    pump_control_update();
    assert(!running);
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    soil = SOIL_TARGET_PERCENT;
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(!running);
    soil = 20;
    pump_control_command({PumpCommand::TurnOff, 0});
    clockMs += PUMP_COOLDOWN_TIME;
    pump_control_update();
    assert(!running);
    pump_control_command({PumpCommand::Automatic, 0});
    pump_control_update();
    assert(!running); // A manual override must not bypass the session interval.
    clockMs += IRRIGATION_SESSION_INTERVAL;
    pump_control_update();
    assert(running);

    reset();
    clockMs = std::numeric_limits<unsigned long>::max() - 500UL;
    assert(pump_control_command({PumpCommand::TurnOn, 1}).accepted);
    clockMs += 1000UL;
    pump_control_update();
    assert(!running);
    std::cout << "PASS duration, cooldown, water safety, automatic watering and clock wrap\n";
}

static void testRulebaseIntegration(){
    reset();
    soil = 20;
    pump_control_sample(22, 65, 20000, 0);
    clockMs = PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    soilValid = false;
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(!running);
    assert(std::strcmp(pump_control_state().stopReason, "SOIL_SENSOR_FAULT") == 0);

    reset();
    soil = 20;
    pump_control_sample(22, 65, 20000, 0);
    clockMs = PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    water = false;
    ++clockMs; // Safety must run before the next one-second rule check.
    pump_control_update();
    assert(!running);
    assert(std::strcmp(pump_control_state().stopReason, "WATER_EMPTY") == 0);

    reset();
    soil = 20;
    pump_control_sample(22, 65, 20000, 0);
    clockMs = PUMP_CONTROL_INTERVAL;
    pump_control_update();
    clockMs += irrigation_pulse_duration_ms(IRRIGATION_PULSE_MAX_ML);
    pump_control_update();
    assert(!running);
    assert(pump_control_command({PumpCommand::TurnOff, 0}).accepted);
    clockMs += IRRIGATION_SOAK_TIME;
    pump_control_update();
    assert(!running && starts == 1); // Off during soak cancels the next pulse.

    reset();
    soil = 20;
    pump_control_sample(22, 65, 20000, 0);
    clockMs = PUMP_CONTROL_INTERVAL;
    pump_control_update();
    for(int pulse = 0; pulse < 2; ++pulse){
        assert(running);
        clockMs += irrigation_pulse_duration_ms(IRRIGATION_PULSE_MAX_ML);
        pump_control_update();
        assert(!running);
        clockMs += IRRIGATION_SOAK_TIME;
        pump_control_update();
    }
    assert(!running && starts == 2);
    assert(std::strcmp(pump_control_state().mode, "automatic_locked") == 0);
    clockMs += IRRIGATION_SESSION_INTERVAL;
    pump_control_update();
    assert(!running); // R4 lock survives the normal session wait.
    assert(pump_control_command({PumpCommand::Automatic, 0}).accepted);
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    assert(pump_control_command({PumpCommand::TurnOff, 0}).accepted);
    clockMs += IRRIGATION_SOAK_TIME;
    pump_control_update();
    assert(!running); // Off cancels the whole session, not just this pulse.

    reset();
    assert(pump_control_command({PumpCommand::TurnOn, 5}).accepted);
    clockMs = 4000;
    assert(pump_control_command({PumpCommand::Automatic, 0}).accepted);
    assert(pump_control_state().remainingSeconds == 1);
    clockMs = 5000;
    pump_control_update();
    assert(!running); // Switching to auto cannot extend a manual deadline.

    reset();
    soil = 40;
    // 2026-12-12 12:00 UTC = 19:00 GMT+7. MQTT uses UTC SNTP.
    pump_control_sample(22, 65, 20000, 1797076800LL);
    clockMs = PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(!running);
    pump_control_sample(22, 65, 20000, 1797112800LL); // 05:00 local next day.
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(!running);
    pump_control_sample(22, 65, 20000, 1797120000LL); // 07:00 local.
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);

    reset();
    soil = 20;
    pump_control_sample(22, 65, 20000, 1797033600LL);
    // Manual watering is counted toward the automatic daily budget.
    assert(pump_control_command({PumpCommand::TurnOn, 150}).accepted);
    clockMs = 150000;
    pump_control_update();
    assert(!running);
    pump_control_command({PumpCommand::Automatic, 0});
    clockMs += PUMP_COOLDOWN_TIME;
    pump_control_update();
    assert(!running);
    pump_control_sample(22, 65, 20000, 1797120000LL); // New local day.
    clockMs += PUMP_CONTROL_INTERVAL;
    pump_control_update();
    assert(running);
    std::cout << "PASS rulebase pulses, sensor safety, lock/unlock, MQTT overrides, local night and daily budget\n";
}

static void testHistory(){
    Preferences::flash.clear();
    command_history_init();
    assert(command_history_reserve("garden-1", "same-id"));
    command_history_complete("garden-1", "same-id", {true, "OK", "pump started"});
    command_history_init(); // Simulated reboot reads persisted records.
    const auto* record = command_history_find("garden-1", "same-id");
    assert(record && record->accepted);
    assert(command_history_find("garden-2", "same-id") == nullptr);
    assert(command_history_reserve("garden-1", "interrupted"));
    command_history_init();
    record = command_history_find("garden-1", "interrupted");
    assert(record && !record->accepted && std::strcmp(record->code, "INTERRUPTED") == 0);
    Preferences::failWrites = true;
    assert(!command_history_reserve("garden-1", "failed-write"));
    assert(command_history_find("garden-1", "failed-write") == nullptr);
    Preferences::failWrites = false;
    for(int i = 0; i < 20; ++i){
        const auto id = std::string("next-") + std::to_string(i);
        assert(command_history_reserve("garden-1", id.c_str()));
    }
    command_history_init();
    assert(command_history_find("garden-1", "next-19"));
    assert(command_history_find("garden-1", "same-id") == nullptr);
    std::cout << "PASS persisted history, reset interruption, storage failure and device isolation\n";
}

int main(){
    testProtocol();
    testPump();
    testRulebaseIntegration();
    testHistory();
}
