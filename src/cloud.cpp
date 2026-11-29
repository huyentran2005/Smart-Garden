#include "config.h"
#include "cloud.h"
#include "secrets.h"
#include <WiFi.h>
#include <LittleFS.h>
#include <PubSubClient.h>

static bool fsReady = false;
static unsigned long lastSend = 0;
static unsigned long lastRetry = 0;
static unsigned long lastQueueCheck = 0;

static bool ensureOfflineQueueFile(){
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
String mqttTopic = MQTT_TOPIC;

void wifi_init(){
    WiFi.mode(WIFI_STA);
    WiFi.persistent(false);
    WiFi.setAutoReconnect(true);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);

    Serial.println("Connecting to WiFi");

    int retry = 0;
    while(WiFi.status() != WL_CONNECTED && retry < 20){
        delay(500);
        Serial.print(".");
        retry++;
    }

    if(WiFi.status() == WL_CONNECTED){
        Serial.println("\nWiFi connected!");
        Serial.print("IP address: ");
        Serial.println(WiFi.localIP());
    } else {
        Serial.println("\nWiFi connection failed!");
        Serial.printf("WiFi status: %d\n", static_cast<int>(WiFi.status()));
    }
}

bool wifi_isConnected(){
    return WiFi.status() == WL_CONNECTED;
}

void wifi_disconnect(){
    WiFi.disconnect();
}

void wifi_reconnect(){
    if(!wifi_isConnected()){
        Serial.println("Reconnecting to WiFi...");
        WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    }
}

void cloud_init(){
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

    mqtt.setServer(MQTT_SERVER, MQTT_PORT);
    mqtt.setBufferSize(256);
    Serial.println("Cloud initialized!");
}

bool cloud_isConnected(){
    return wifi_isConnected() && mqtt.connected();
}

// Kết nối đến MQTT broker
bool mqtt_connect(){
    if(!wifi_isConnected()) return false;

    if(mqtt.connected()) return true;

    bool success;
    if(String(MQTT_USERNAME).isEmpty()){
        success = mqtt.connect(MQTT_CLIENT_ID);
    } else {
        success = mqtt.connect(MQTT_CLIENT_ID, MQTT_USERNAME, MQTT_PASSWORD);
    }

    if(success){
        Serial.println("MQTT connected!");
    } else {
        Serial.printf("MQTT connection failed; state: %d\n", mqtt.state());
    }
    return success;
}

bool mqtt_send(const SensorData& data){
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
    if(!ensureOfflineQueueFile()) return false;

    File file = LittleFS.open(OFFLINE_FILE, "r");
    if(!file) return false;

    bool pending = file.size() > 0;
    file.close();
    return pending;
}

void cloud_clear_offline(){
    if(fsReady){
        LittleFS.remove(OFFLINE_FILE);
        ensureOfflineQueueFile();
    }
}

static bool parseData(String line, SensorData& data){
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
    if(!wifi_isConnected()){
        if(millis() - lastRetry >= RETRY_INTERVAL){
            lastRetry = millis();
            wifi_reconnect();
        }
        return;
    }

    if(!mqtt.connected()){
        if(millis() - lastRetry >= RETRY_INTERVAL){
            lastRetry = millis();
            mqtt_connect();
        }
        return ;
    }

    mqtt.loop();
    if(millis() - lastQueueCheck >= QUEUE_CHECK_INTERVAL){
        lastQueueCheck = millis();
        cloud_sync();
    }
}
