#include "command_history.h"
#include <Arduino.h>
#include <Preferences.h>
#include <cstring>

static constexpr size_t HISTORY_SIZE = 16;
static CommandRecord records[HISTORY_SIZE];
static size_t nextRecord = 0;
static Preferences preferences;
static bool ready = false;

void command_history_init(){
    // Mở NVS và nạp lịch sử lệnh để nhận biết lệnh trùng sau khi khởi động lại.
    ready = preferences.begin("garden-commands", false);
    if(!ready) return;
    if(preferences.isKey("records") && preferences.getBytesLength("records") == sizeof(records)){
        preferences.getBytes("records", records, sizeof(records));
        for(auto& record : records){
            record.deviceId[sizeof(record.deviceId) - 1] = '\0';
            record.commandId[sizeof(record.commandId) - 1] = '\0';
            record.code[sizeof(record.code) - 1] = '\0';
            record.message[sizeof(record.message) - 1] = '\0';
        }
    }
    nextRecord = preferences.getUInt("next", 0) % HISTORY_SIZE;
}

const CommandRecord* command_history_find(const char* deviceId, const char* commandId){
    // Tìm theo mã thiết bị và mã lệnh; trả về nullptr nếu chưa có trong lịch sử.
    for(const auto& record : records){
        if(std::strcmp(record.deviceId, deviceId) == 0 &&
           std::strcmp(record.commandId, commandId) == 0) return &record;
    }
    return nullptr;
}

bool command_history_reserve(const char* deviceId, const char* commandId){
    // Lưu dấu nhận lệnh vào flash trước khi điều khiển relay để tránh thực hiện lại.
    if(!ready) return false;
    const CommandRecord previous = records[nextRecord];
    auto& record = records[nextRecord];
    record = CommandRecord{};
    snprintf(record.deviceId, sizeof(record.deviceId), "%s", deviceId);
    snprintf(record.commandId, sizeof(record.commandId), "%s", commandId);
    snprintf(record.code, sizeof(record.code), "INTERRUPTED");
    snprintf(record.message, sizeof(record.message), "command reserved; result unavailable after restart");
    // Persist BEFORE operating the relay. A reset cannot replay this command.
    if(preferences.putBytes("records", records, sizeof(records)) != sizeof(records)){
        records[nextRecord] = previous;
        return false;
    }
    nextRecord = (nextRecord + 1) % HISTORY_SIZE;
    preferences.putUInt("next", nextRecord);
    return true;
}

void command_history_complete(const char* deviceId, const char* commandId, const PumpResult& result){
    // Cập nhật và lưu kết quả của lệnh đã được ghi nhận trước đó.
    for(auto& record : records){
        if(std::strcmp(record.deviceId, deviceId) != 0 ||
           std::strcmp(record.commandId, commandId) != 0) continue;
        record.accepted = result.accepted;
        snprintf(record.code, sizeof(record.code), "%s", result.code);
        snprintf(record.message, sizeof(record.message), "%s", result.message);
        if(preferences.putBytes("records", records, sizeof(records)) != sizeof(records)){
            Serial.println("Command result could not be persisted; reservation remains on flash.");
        }
        return;
    }
}
