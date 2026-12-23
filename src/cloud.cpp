#include "config.h"
#include "cloud.h"
#include <WiFi.h>
#include <LittleFS.h>
#include <PubSubClient.h>
#include <ArduinoJson.h>
#include <time.h>
#include "pump_control.h"
#include "mqtt_command.h"
#include "command_history.h"

static bool fsReady = false;
static unsigned long lastSend = 0;
static unsigned long lastRetry = 0;
static unsigned long lastQueueCheck = 0;

static bool ensureOfflineQueueFile(){
    // Bảo đảm tệp hàng đợi ngoại tuyến tồn tại trước khi sử dụng.
    if(!fsReady) return false;

    File file = LittleFS.open(OFFLINE_FILE, "a");
    if(!file){
        Serial.println("[LittleFS] Cannot create offline queue file.");
        return false;
    }
    file.close();
    return true;
}

WiFiClient wifiClient;
PubSubClient mqtt(wifiClient);
static String mqttDeviceId;
static String mqttTopic;
static String mqttClientId;
static String mqttHost;
static unsigned long mqttConfigurationRevision = ~0UL;
static unsigned int mqttAuthorizationFailures = 0;
static String commandTopic;
static String ackTopic;
static String statusTopic;
static String lastStatus;
static unsigned long lastStatusAttempt = 0;
static unsigned long lastStatusSent = 0;
static bool timeStarted = false;

static String statusJson(){
    // Đóng gói trạng thái bơm, phao, chế độ và lý do dừng thành JSON.
    const PumpState state = pump_control_state();
    StaticJsonDocument<384> json;
    json["online"] = true;
    json["deviceId"] = wifi_device_id();
    json["pump"] = state.pump;
    json["water"] = state.water;
    json["mode"] = state.mode;
    json["stopReason"] = state.stopReason;
    json["remainingSeconds"] = state.remainingSeconds;
    String payload;
    serializeJson(json, payload);
    return payload;
}

static void publishStatus(bool force = false){
    // Gửi trạng thái khi thay đổi hoặc đến kỳ nhắc lại; force cho phép yêu cầu gửi ngay.
    if(!cloud_isConnected()) return;
    if(!force && millis() - lastStatusAttempt < 250UL) return;
    lastStatusAttempt = millis();
    const String payload = statusJson();
    if(!force && payload == lastStatus && millis() - lastStatusSent < 30000UL) return;
    if(mqtt.publish(statusTopic.c_str(), payload.c_str(), true)){
        lastStatus = payload;
        lastStatusSent = millis();
    }
}

static void publishAck(const std::string& id, const PumpResult& result, bool duplicate = false){
    // Gửi xác nhận kết quả xử lý lệnh cùng trạng thái phần cứng hiện tại.
    StaticJsonDocument<512> json;
    json["deviceId"] = mqttDeviceId;
    if(id.empty()) json["commandId"] = nullptr;
    else json["commandId"] = id.c_str();
    json["accepted"] = result.accepted;
    json["code"] = result.code;
    json["message"] = result.message;
    json["duplicate"] = duplicate;
    const PumpState state = pump_control_state();
    json["pump"] = state.pump;
    json["water"] = state.water;
    json["mode"] = state.mode;
    String payload;
    serializeJson(json, payload);
    if(!mqtt.publish(ackTopic.c_str(), payload.c_str(), false)){
        Serial.println("MQTT ACK publish failed; resend the same commandId to retrieve its result.");
    }
}

static void receiveCommand(char* topic, byte* payload, unsigned int length){
    // Nhận và kiểm tra lệnh MQTT, chống lặp lệnh, xử lý rồi gửi xác nhận và trạng thái.
    if(commandTopic != topic) return;
    const auto command = parse_mqtt_command(reinterpret_cast<const char*>(payload), length, time(nullptr));
    if(!command.commandId.empty()){
        const auto* previous = command_history_find(mqttDeviceId.c_str(), command.commandId.c_str());
        if(previous != nullptr){
            publishAck(command.commandId,
                {previous->accepted, previous->code, previous->message}, true);
            return;
        }
    }
    if(!command.valid){
        publishAck(command.commandId, command.error);
        return;
    }
    if(!command_history_reserve(mqttDeviceId.c_str(), command.commandId.c_str())){
        // Turning off is idempotent and must remain possible even if flash fails.
        const PumpResult result = command.request.command == PumpCommand::TurnOff
            ? pump_control_command(command.request)
            : PumpResult{false, "STORAGE_ERROR", "cannot persist command; pump command rejected"};
        publishAck(command.commandId, result);
        publishStatus(true);
        return;
    }
    const PumpResult result = pump_control_command(command.request);
    command_history_complete(mqttDeviceId.c_str(), command.commandId.c_str(), result);
    publishAck(command.commandId, result);
    publishStatus(true);
}

static void updateMqttIdentity(){
    // Cập nhật kết nối và topic MQTT khi mã thiết bị hoặc cấu hình broker thay đổi.
    const String& deviceId = wifi_device_id();
    const unsigned long revision = wifi_configuration_revision();
    if(mqttDeviceId == deviceId && mqttConfigurationRevision == revision) return;
    if(mqtt.connected()) mqtt.publish(statusTopic.c_str(), "{\"online\":false}", true);
    mqtt.disconnect();
    const auto& settings = wifi_mqtt_settings();
    mqttHost = settings.host;
    mqtt.setServer(mqttHost.c_str(), settings.port);
    mqttConfigurationRevision = revision;
    mqttAuthorizationFailures = 0;
    mqttDeviceId = deviceId;
    mqttClientId = "sg-" + deviceId;
    mqttTopic = "smartgarden/" + deviceId + "/telemetry";
    commandTopic = "smartgarden/" + deviceId + "/commands";
    ackTopic = "smartgarden/" + deviceId + "/acks";
    statusTopic = "smartgarden/" + deviceId + "/status";
    lastStatus = "";
    Serial.printf("MQTT telemetry topic: %s\n", mqttTopic.c_str());
}

void cloud_init(){
    // Khởi tạo hệ thống tệp, hàng đợi ngoại tuyến, MQTT và lịch sử lệnh.
    fsReady = LittleFS.begin(false);

    if(!fsReady){
        Serial.println("LittleFS mount failed; formatting filesystem...");
        fsReady = LittleFS.begin(true);
    }

    if(!fsReady){
        Serial.println("LittleFS initialization failed; offline queue disabled.");
    } else {
        if(!LittleFS.exists(OFFLINE_FILE) && LittleFS.exists(BACKUP_FILE)){
            LittleFS.rename(BACKUP_FILE, OFFLINE_FILE);
        } else if(LittleFS.exists(OFFLINE_FILE) && LittleFS.exists(BACKUP_FILE)){
            LittleFS.remove(BACKUP_FILE);
        }
        LittleFS.remove(TEMP_FILE);
        ensureOfflineQueueFile();
    }

    mqtt.setBufferSize(1024);
    mqtt.setSocketTimeout(1);
    mqtt.setCallback(receiveCommand);
    command_history_init();
    Serial.println("Cloud initialized!");
}

bool cloud_isConnected(){
    // Kiểm tra Wi-Fi, mã thiết bị và kết nối MQTT có sẵn sàng truyền dữ liệu hay không.
    return wifi_isConnected() && !wifi_device_id().isEmpty() &&
           mqttDeviceId == wifi_device_id() && mqtt.connected();
}

// Kết nối đến MQTT broker
bool mqtt_connect(){
    // Kết nối broker, đăng ký topic lệnh và gửi trạng thái khi kết nối thành công.
    if(!wifi_isConnected() || wifi_device_id().isEmpty()) return false;
    updateMqttIdentity();

    if(mqtt.connected()) return true;

    const auto& settings = wifi_mqtt_settings();
    bool success;
    if(settings.username.isEmpty()){
        success = mqtt.connect(mqttClientId.c_str(), statusTopic.c_str(), 1, true, "{\"online\":false}");
    } else {
        success = mqtt.connect(mqttClientId.c_str(), settings.username.c_str(), settings.password.c_str(),
                               statusTopic.c_str(), 1, true, "{\"online\":false}");
    }

    if(success){
        mqttAuthorizationFailures = 0;
        if(!mqtt.subscribe(commandTopic.c_str(), 1)){
            Serial.println("MQTT command subscription failed; reconnecting.");
            mqtt.publish(statusTopic.c_str(), "{\"online\":false}", true);
            mqtt.disconnect();
            return false;
        }
        Serial.printf("MQTT connected; commands: %s\n", commandTopic.c_str());
        publishStatus(true);
    } else {
        Serial.printf("MQTT connection failed; state: %d\n", mqtt.state());
        if((mqtt.state() == MQTT_CONNECT_BAD_CREDENTIALS || mqtt.state() == MQTT_CONNECT_UNAUTHORIZED) &&
           ++mqttAuthorizationFailures == 3) wifi_open_setup();
    }
    return success;
}

bool mqtt_send(const SensorData& data){
    // Gửi số đo khi MQTT sẵn sàng và đã đủ khoảng thời gian giữa hai lần gửi.
    if(!cloud_isConnected()) return false;
    if(lastSend != 0 && millis() - lastSend < SEND_INTERVAL){
        return false;
    }

    String payload = "{\"temperature\":" + String(data.temp, 2) +
        ",\"airHumidity\":" + String(data.air, 2) +
        ",\"soil\":" + String(data.soil, 2) +
        ",\"light\":" + String(data.light, 2) +
        ",\"pump\":" + String(data.pump ? "true" : "false") +
        ",\"water\":" + String(data.water ? "true" : "false") + "}";
    
    bool success = mqtt.publish(
        mqttTopic.c_str(),
        payload.c_str(),
        false
    );

    if(success){
        lastSend = millis();
        Serial.println("[MQTT] Telemetry published.");
    } else {
        Serial.printf("[MQTT] Publish failed; state: %d\n", mqtt.state());
    }
    return success;
}

bool cloud_save_offline(const SensorData& data){
    // Ghi mẫu cảm biến vào hàng đợi trên flash khi chưa gửi được lên broker.
    if(!ensureOfflineQueueFile()) return false;

    File file = LittleFS.open(OFFLINE_FILE, "a");
    if(!file) return false;

    if(file.size() >= MAX_OFFLINE_FILE_SIZE){
        Serial.println("Offline queue is full; sample discarded.");
        file.close();
        return false;
    }

    String line =
        String(data.temp, 2)+ ","+
        String(data.air, 2)+ ","+
        String(data.soil, 2)+ ","+
        String(data.light, 2)+ ","+
        String(data.pump ? 1 : 0)+ ","+
        String(data.water ? 1 : 0);

    bool success = file.println(line) > 0;
    file.close();
    return success;
}

bool cloud_has_pending(){
    // Kiểm tra hàng đợi ngoại tuyến có dữ liệu đang chờ gửi hay không.
    if(!ensureOfflineQueueFile()) return false;

    File file = LittleFS.open(OFFLINE_FILE, "r");
    if(!file) return false;

    bool pending = file.size() > 0;
    file.close();
    return pending;
}

void cloud_clear_offline(){
    // Xóa dữ liệu ngoại tuyến và tạo lại tệp hàng đợi rỗng.
    if(fsReady){
        LittleFS.remove(OFFLINE_FILE);
        ensureOfflineQueueFile();
    }
}

static bool parseData(String line, SensorData& data){
    // Đổi một dòng đã lưu thành mẫu cảm biến, hỗ trợ cả định dạng cũ.
    int pump = 0;
    int water = 0;
    int count = sscanf(
        line.c_str(),
        "%f,%f,%f,%f,%d,%d",
        &data.temp,
        &data.air,
        &data.soil,
        &data.light,
        &pump,
        &water
    );

    // Keep queued rows written by older firmware readable. Their water
    // state was not recorded, so report 0 (unknown/empty) conservatively.
    if(count != 5 && count != 6) return false;
    data.pump = pump != 0;
    data.water = count == 6 && water != 0;
    return true;
}

static bool replaceQueueWithRemaining(File& source){
    // Thay hàng đợi bằng phần chưa gửi, sử dụng tệp tạm và bản sao lưu.
    LittleFS.remove(TEMP_FILE);
    File temp = LittleFS.open(TEMP_FILE, "w");
    if(!temp){
        source.close();
        return false;
    }

    while(source.available()){
        String line = source.readStringUntil('\n');
        line.trim();

        if(!line.isEmpty()){
            temp.println(line);
        }
    }

    const size_t remainingSize = temp.size();
    source.close();
    temp.close();

    if(remainingSize == 0){
        LittleFS.remove(TEMP_FILE);
        LittleFS.remove(OFFLINE_FILE);
        return ensureOfflineQueueFile();
    }

    LittleFS.remove(BACKUP_FILE);
    if(!LittleFS.rename(OFFLINE_FILE, BACKUP_FILE)){
        LittleFS.remove(TEMP_FILE);
        return false;
    }

    if(!LittleFS.rename(TEMP_FILE, OFFLINE_FILE)){
        LittleFS.rename(BACKUP_FILE, OFFLINE_FILE);
        return false;
    }

    LittleFS.remove(BACKUP_FILE);
    return true;
}

void cloud_sync(){
    // Gửi dần dữ liệu ngoại tuyến và loại mẫu khỏi hàng đợi sau khi gửi thành công.
    if(!cloud_isConnected() || !cloud_has_pending())
        return;
    
    if(lastSend != 0 && millis() - lastSend < SEND_INTERVAL)
        return;
    
    File source = LittleFS.open(OFFLINE_FILE, "r");
    if(!source) return;

    String firstLine = source.readStringUntil('\n');
    firstLine.trim();

    if(firstLine.isEmpty()){
        source.close();
        return;
    }

    SensorData data;
    if(!parseData(firstLine, data)){
        Serial.println("Invalid offline queue row discarded.");
        if(!replaceQueueWithRemaining(source)){
            Serial.println("Queue update failed!");
        }
        return;
    }

    if(!mqtt_send(data)){
        source.close();
        return;
    }

    if(!replaceQueueWithRemaining(source)){
        Serial.println("Queue update failed!");
    }
}

void cloud_update(){
    // Duy trì MQTT, nhận lệnh, công bố trạng thái và xử lý hàng đợi theo chu kỳ.
    updateMqttIdentity();
    if(!wifi_isConnected()) return;
    if(mqttDeviceId.isEmpty()) return;
    if(!timeStarted){
        configTime(0, 0, "pool.ntp.org", "time.nist.gov");
        timeStarted = true;
    }

    if(!mqtt.connected()){
        if(millis() - lastRetry >= RETRY_INTERVAL){
            lastRetry = millis();
            mqtt_connect();
        }
        return ;
    }

    mqtt.loop();
    publishStatus();
    if(millis() - lastQueueCheck >= QUEUE_CHECK_INTERVAL){
        lastQueueCheck = millis();
        cloud_sync();
    }
}
