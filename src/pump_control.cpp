#include "pump_control.h"
#include "config.h"
#include "irrigation_rules.h"
#include "soil_sensor.h"
#include "water_pump.h"
#include <Arduino.h>
#include <cmath>

enum class ControlMode { Automatic, ManualOn, ManualOff };
static ControlMode mode = ControlMode::Automatic;
static unsigned long startedAt = 0;
static unsigned long stoppedAt = 0;
static unsigned long lastAutomaticCheck = 0;
static unsigned long runLimit = PUMP_MAX_RUN_TIME;
static bool hasStopped = false;
static const char* stopReason = "BOOT";

struct IrrigationSession {
    bool active = false;
    float targetMl = 0;
    float deliveredMl = 0;
    float soilAtStart = 0;
};
static IrrigationSession session;
static bool sessionHasRun = false;
static unsigned long lastSessionEndAt = 0;
static bool irrigationLocked = false;
static bool sampleReady = false;
static float temperature = NAN;
static float airHumidity = NAN;
static float light = -1;
static bool night = false;
static float waterUsedTodayMl = 0;
static int64_t usageDay = -1;
static unsigned long usageWindowStartedAt = 0;

static bool cooldownFinished(){
    // Kiểm tra bơm chưa từng dừng hoặc đã nghỉ đủ thời gian cấu hình.
    return !hasStopped || millis() - stoppedAt >= PUMP_COOLDOWN_TIME;
}

static bool start(unsigned long duration){
    // Bật bơm, ghi mốc bắt đầu và giới hạn thời lượng của lượt chạy.
    turnOnPump();
    if(!isPumpRunning()) return false;
    startedAt = millis();
    runLimit = duration < PUMP_MAX_RUN_TIME ? duration : PUMP_MAX_RUN_TIME;
    stopReason = "NONE";
    return true;
}

static void stop(const char* reason){
    // Dừng bơm, cộng lượng nước ước tính đã dùng và ghi lý do dừng.
    if(isPumpRunning()){
        turnOffPump();
        stoppedAt = millis();
        hasStopped = true;
        const float delivered = irrigation_volume_ml(stoppedAt - startedAt);
        waterUsedTodayMl += delivered;
        if(session.active) session.deliveredMl += delivered;
    }
    stopReason = reason;
}

static void endSession(const char* reason){
    // Dừng bơm và kết thúc toàn bộ phiên tưới nếu phiên đang hoạt động.
    stop(reason);
    if(session.active){
        session.active = false;
        sessionHasRun = true;
        lastSessionEndAt = millis();
    }
}

void pump_control_init(){
    // Khởi tạo bơm, đặt chế độ tự động và xóa trạng thái phiên tưới trong RAM.
    initWaterPump();
    mode = ControlMode::Automatic;
    startedAt = stoppedAt = lastAutomaticCheck = 0;
    runLimit = PUMP_MAX_RUN_TIME;
    hasStopped = false;
    stopReason = "BOOT";
    session = IrrigationSession{};
    sessionHasRun = irrigationLocked = sampleReady = false;
    lastSessionEndAt = 0;
    temperature = airHumidity = NAN;
    light = -1;
    night = false;
    waterUsedTodayMl = 0;
    usageDay = -1;
    usageWindowStartedAt = millis();
}

void pump_control_sample(float sampledTemperature, float sampledHumidity,
                         float sampledLight, int64_t utcSeconds){
    // Nhận mẫu môi trường, xác định ngày đêm và đặt lại lượng nước đã dùng khi sang ngày mới.
    temperature = sampledTemperature;
    airHumidity = sampledHumidity;
    light = sampledLight;
    sampleReady = true;
    if(utcSeconds >= 1700000000LL){
        const int64_t localSeconds = utcSeconds + TIMEZONE_OFFSET_SEC;
        const int64_t day = localSeconds / 86400;
        const int hour = static_cast<int>((localSeconds % 86400) / 3600);
        night = hour >= NIGHT_START_HOUR || hour < NIGHT_END_HOUR;
        if(usageDay != -1 && day > usageDay) waterUsedTodayMl = 0;
        usageDay = day;
    }
}

PumpResult pump_control_command(const PumpRequest& request){
    // Xử lý lệnh bật tay, tắt tay hoặc tự động và trả kết quả chấp nhận hay từ chối.
    if(request.command == PumpCommand::TurnOff){
        mode = ControlMode::ManualOff;
        endSession("MANUAL_OFF");
        return {true, "OK", "pump turned off"};
    }
    if(request.command == PumpCommand::Automatic){
        mode = ControlMode::Automatic;
        irrigationLocked = false;
        // Keep the current pulse/manual deadline. Changing mode cannot extend it.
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

    if(session.active) endSession("MANUAL_OFF");
    if(!start(request.durationSeconds * 1000UL))
        return {false, "DEVICE_ERROR", "pump could not be started"};
    mode = ControlMode::ManualOn;
    return {true, "OK", "pump started"};
}

void pump_control_update(){
    // Kiểm tra điều kiện dừng và điều phối rulebase, xung bơm cùng thời gian chờ.
    if(usageDay == -1 && millis() - usageWindowStartedAt >= 86400000UL){
        waterUsedTodayMl = 0;
        usageWindowStartedAt = millis();
    }

    // Physical safety and duration checks run on every loop, also without MQTT.
    if(isPumpRunning()){
        const unsigned long elapsed = millis() - startedAt;
        if(!isWaterAvailable()){
            endSession("WATER_EMPTY");
            if(mode == ControlMode::ManualOn) mode = ControlMode::ManualOff;
        } else if(elapsed >= runLimit){
            stop(elapsed >= PUMP_MAX_RUN_TIME ? "MAX_RUN_TIME" : "DURATION_REACHED");
            if(mode == ControlMode::ManualOn) mode = ControlMode::ManualOff;
        }
    }

    if(mode != ControlMode::Automatic ||
       millis() - lastAutomaticCheck < PUMP_CONTROL_INTERVAL) return;
    lastAutomaticCheck = millis();
    const int raw = soil_read_raw();
    const bool soilValid = soil_raw_is_valid(raw);
    const float soil = soil_percent_from_raw(raw);
    if(!isWaterAvailable()){
        if(session.active || isPumpRunning()) endSession("WATER_EMPTY");
        return;
    }
    if(!soilValid || !std::isfinite(soil)){
        if(session.active || isPumpRunning()) endSession("SOIL_SENSOR_FAULT");
        return;
    }
    if(soil >= SOIL_TARGET_PERCENT){
        if(session.active || isPumpRunning()) endSession("SOIL_TARGET_REACHED");
        return;
    }
    if(isPumpRunning()) return;

    if(session.active){
        if(millis() - stoppedAt < IRRIGATION_SOAK_TIME || !cooldownFinished()) return;
        if(irrigation_no_response(session.deliveredMl, session.soilAtStart, soil)){
            irrigationLocked = true;
            endSession("SOIL_NO_RESPONSE");
            return;
        }
    } else {
        if(irrigationLocked || !sampleReady || !cooldownFinished()) return;
        if(sessionHasRun && millis() - lastSessionEndAt < IRRIGATION_SESSION_INTERVAL) return;
        const IrrigationInputs inputs = {
            soil, soilValid, temperature, airHumidity, light,
            true, night, waterUsedTodayMl
        };
        const auto decision = irrigation_evaluate(inputs);
        if(!decision.water) return;
        session = IrrigationSession{};
        session.active = true;
        session.targetMl = decision.volumeMl;
        session.soilAtStart = soil;
    }

    const float pulse = irrigation_next_pulse_ml(
        session.targetMl, session.deliveredMl, waterUsedTodayMl);
    if(pulse <= 0){
        endSession("DURATION_REACHED");
    } else if(!start(irrigation_pulse_duration_ms(pulse))){
        endSession("DEVICE_ERROR");
    }
}

PumpState pump_control_state(){
    // Tổng hợp trạng thái bơm, nước, chế độ, lý do dừng và số giây chạy còn lại.
    const bool running = isPumpRunning();
    const unsigned long elapsed = millis() - startedAt;
    return {
        running,
        isWaterAvailable(),
        mode == ControlMode::Automatic ? (irrigationLocked ? "automatic_locked" : "automatic") :
            mode == ControlMode::ManualOn ? "manual_on" : "manual_off",
        stopReason,
        running && elapsed < runLimit ? static_cast<uint32_t>((runLimit - elapsed + 999UL) / 1000UL) : 0
    };
}
