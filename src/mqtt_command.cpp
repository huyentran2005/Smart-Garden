#include "mqtt_command.h"
#include "config.h"
#include <ArduinoJson.h>
#include <cstring>

static bool validId(const char* id){
    // Kiểm tra độ dài và các ký tự cho phép trong mã lệnh.
    if(id == nullptr || std::strlen(id) == 0 || std::strlen(id) > 64) return false;
    for(const char* p = id; *p; ++p){
        if(!((*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') ||
             (*p >= '0' && *p <= '9') || *p == '-' || *p == '_' || *p == '.')) return false;
    }
    return true;
}

// Strict UTC format; independent of the host's timezone and daylight saving.
static int64_t parseUtc(const char* value){
    // Kiểm tra chuỗi UTC rồi đổi sang giây Unix; trả về -1 nếu sai định dạng hoặc giá trị.
    if(value == nullptr || std::strlen(value) != 20) return -1;
    int numbers[6] = {};
    const int starts[] = {0, 5, 8, 11, 14, 17};
    const int widths[] = {4, 2, 2, 2, 2, 2};
    if(value[4] != '-' || value[7] != '-' || value[10] != 'T' ||
       value[13] != ':' || value[16] != ':' || value[19] != 'Z') return -1;
    for(int i = 0; i < 6; ++i){
        for(int j = 0; j < widths[i]; ++j){
            const char c = value[starts[i] + j];
            if(c < '0' || c > '9') return -1;
            numbers[i] = numbers[i] * 10 + c - '0';
        }
    }
    const int year = numbers[0], month = numbers[1], day = numbers[2];
    const auto leap = [](int y){ return y % 4 == 0 && (y % 100 != 0 || y % 400 == 0); };
    const int months[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    if(year < 1970 || year > 2100 || month < 1 || month > 12 || day < 1 ||
       day > months[month - 1] + (month == 2 && leap(year) ? 1 : 0) ||
       numbers[3] > 23 || numbers[4] > 59 || numbers[5] > 59) return -1;
    int64_t days = day - 1;
    for(int y = 1970; y < year; ++y) days += leap(y) ? 366 : 365;
    for(int m = 1; m < month; ++m) days += months[m - 1] + (m == 2 && leap(year) ? 1 : 0);
    return days * 86400 + numbers[3] * 3600 + numbers[4] * 60 + numbers[5];
}

ParsedMqttCommand parse_mqtt_command(const char* payload, size_t length, int64_t now){
    // Đọc JSON và kiểm tra mã lệnh, hành động, thời lượng cùng hạn sử dụng.
    ParsedMqttCommand result;
    if(length == 0 || length > 512) return result;
    StaticJsonDocument<1024> json;
    if(deserializeJson(json, payload, length) || !json.is<JsonObject>()) return result;
    const char* id = json["commandId"];
    if(!validId(id) || json["commandId"].as<JsonString>().size() != std::strlen(id)) return result;
    result.commandId = id;
    const char* action = json["action"];
    if(action == nullptr || json["action"].as<JsonString>().size() != std::strlen(action)) return result;
    if(std::strcmp(action, "pump_on") == 0) result.request.command = PumpCommand::TurnOn;
    else if(std::strcmp(action, "pump_off") == 0) result.request.command = PumpCommand::TurnOff;
    else if(std::strcmp(action, "pump_auto") == 0) result.request.command = PumpCommand::Automatic;
    else return result;

    if(result.request.command == PumpCommand::TurnOn){
        const JsonVariantConst duration = json["durationSeconds"];
        if(duration.isNull()) result.request.durationSeconds = PUMP_MAX_RUN_TIME / 1000UL;
        else if(duration.is<uint32_t>()) result.request.durationSeconds = duration.as<uint32_t>();
        else {
            result.error = {false, "INVALID_DURATION", "durationSeconds must be an integer"};
            return result;
        }
        if(result.request.durationSeconds < 1 ||
           result.request.durationSeconds > PUMP_MAX_RUN_TIME / 1000UL){
            result.error = {false, "INVALID_DURATION", "durationSeconds must be between 1 and 900"};
            return result;
        }
    }

    const JsonVariantConst expiry = json["expiresAt"];
    if(expiry.isNull()){
        if(result.request.command != PumpCommand::TurnOff){
            result.error = {false, "INVALID_COMMAND", "pump_on and pump_auto require expiresAt"};
            return result;
        }
    } else {
        const int64_t expiresAt = expiry.is<const char*>() ? parseUtc(expiry.as<const char*>()) :
            expiry.is<int64_t>() ? expiry.as<int64_t>() : -1;
        if(expiresAt <= 0){
            result.error = {false, "INVALID_COMMAND", "expiresAt must be UTC ISO-8601 or Unix seconds"};
            return result;
        }
        if(now < 1704067200LL){
            result.error = {false, "CLOCK_NOT_READY", "waiting for network time"};
            return result;
        }
        if(expiresAt <= now){
            result.error = {false, "EXPIRED", "command has expired"};
            return result;
        }
    }
    result.valid = true;
    return result;
}
