#include "pump_control.h"
#include "mqtt_command.h"
#include "command_history.h"
#include "config.h"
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
static unsigned starts = 0;

unsigned long millis() { return clockMs; }
void initWaterPump() { running = false; }
void turnOnPump() { if(water) { running = true; ++starts; } }
void turnOffPump() { running = false; }
bool isPumpRunning() { return running; }
bool isWaterAvailable() { return water; }
float soil_read_percent() { return soil; }

static void reset(){
    clockMs = 0;
    water = true;
    soil = 50;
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
    assert(running);
    clockMs += PUMP_MAX_RUN_TIME;
    pump_control_update();
    assert(!running);
    clockMs += PUMP_COOLDOWN_TIME;
    pump_control_update();
    assert(running);
    soil = 45;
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
    assert(running);

    reset();
    clockMs = std::numeric_limits<unsigned long>::max() - 500UL;
    assert(pump_control_command({PumpCommand::TurnOn, 1}).accepted);
    clockMs += 1000UL;
    pump_control_update();
    assert(!running);
    std::cout << "PASS duration, cooldown, water safety, automatic watering and clock wrap\n";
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
    testHistory();
}
