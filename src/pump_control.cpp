#include "pump_control.h"
#include "config.h"
#include "soil_sensor.h"
#include "water_pump.h"
#include <Arduino.h>

enum class ControlMode { Automatic, ManualOn, ManualOff };
static ControlMode mode = ControlMode::Automatic;
static unsigned long startedAt = 0;
static unsigned long stoppedAt = 0;
static unsigned long lastAutomaticCheck = 0;
static unsigned long manualDuration = PUMP_MAX_RUN_TIME;
static bool hasStopped = false;
static const char* stopReason = "BOOT";

static bool cooldownFinished(){
    return !hasStopped || millis() - stoppedAt >= PUMP_COOLDOWN_TIME;
}

static void stop(const char* reason){
    if(isPumpRunning()){
        turnOffPump();
        stoppedAt = millis();
        hasStopped = true;
    }
    stopReason = reason;
}

void pump_control_init(){
    initWaterPump();
    mode = ControlMode::Automatic;
    startedAt = stoppedAt = lastAutomaticCheck = 0;
    manualDuration = PUMP_MAX_RUN_TIME;
    hasStopped = false;
    stopReason = "BOOT";
}

PumpResult pump_control_command(const PumpRequest& request){
    if(request.command == PumpCommand::TurnOff){
        mode = ControlMode::ManualOff;
        stop("MANUAL_OFF");
        return {true, "OK", "pump turned off"};
    }
    if(request.command == PumpCommand::Automatic){
        mode = ControlMode::Automatic;
        return {true, "OK", "automatic mode enabled"};
    }
    if(request.command != PumpCommand::TurnOn){
        return {false, "INVALID_COMMAND", "unknown pump command"};
    }
    if(request.durationSeconds < 1 ||
       request.durationSeconds > PUMP_MAX_RUN_TIME / 1000UL){
        return {false, "INVALID_DURATION", "duration must be between 1 and 900 seconds"};
    }
    if(!isWaterAvailable()) return {false, "WATER_EMPTY", "water tank is empty"};
    if(isPumpRunning()) return {false, "PUMP_ALREADY_RUNNING", "pump is already running"};
    if(!cooldownFinished()) return {false, "COOLING_DOWN", "pump is cooling down"};

    turnOnPump();
    if(!isPumpRunning()) return {false, "DEVICE_ERROR", "pump could not be started"};
    mode = ControlMode::ManualOn;
    startedAt = millis();
    manualDuration = request.durationSeconds * 1000UL;
    stopReason = "NONE";
    return {true, "OK", "pump started"};
}

void pump_control_update(){
    if(isPumpRunning()){
        const unsigned long elapsed = millis() - startedAt;
        const char* reason = nullptr;
        if(!isWaterAvailable()) reason = "WATER_EMPTY";
        else if(elapsed >= PUMP_MAX_RUN_TIME) reason = "MAX_RUN_TIME";
        else if(mode == ControlMode::ManualOn && elapsed >= manualDuration)
            reason = "DURATION_REACHED";
        if(reason != nullptr){
            const bool manual = mode == ControlMode::ManualOn;
            stop(reason);
            if(manual) mode = ControlMode::ManualOff;
        }
    }

    if(mode != ControlMode::Automatic ||
       millis() - lastAutomaticCheck < PUMP_CONTROL_INTERVAL) return;
    lastAutomaticCheck = millis();
    const float soil = soil_read_percent();
    if(!isWaterAvailable()){
        if(isPumpRunning()) stop("WATER_EMPTY");
        return;
    }
    if(soil >= PUMP_OFF_SOIL_PERCENT){
        if(isPumpRunning()) stop("SOIL_TARGET_REACHED");
        return;
    }
    if(soil < PUMP_ON_SOIL_PERCENT && !isPumpRunning() && cooldownFinished()){
        turnOnPump();
        if(isPumpRunning()){
            startedAt = millis();
            stopReason = "NONE";
        }
    }
}

PumpState pump_control_state(){
    const bool running = isPumpRunning();
    const unsigned long limit = mode == ControlMode::ManualOn ? manualDuration : PUMP_MAX_RUN_TIME;
    const unsigned long elapsed = millis() - startedAt;
    return {
        running,
        isWaterAvailable(),
        mode == ControlMode::Automatic ? "automatic" :
            mode == ControlMode::ManualOn ? "manual_on" : "manual_off",
        stopReason,
        running && elapsed < limit ? static_cast<uint32_t>((limit - elapsed + 999UL) / 1000UL) : 0
    };
}
