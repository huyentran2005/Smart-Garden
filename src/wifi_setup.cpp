#include "wifi_setup.h"
#include "wifi_setup_page.h"
#include <Arduino.h>
#include <ArduinoJson.h>
#include <DNSServer.h>
#include <Preferences.h>
#include <PubSubClient.h>
#include <WebServer.h>
#include <WiFi.h>
#if __has_include("secrets.h")
#include "secrets.h"
#endif

static constexpr unsigned long CONNECT_TIMEOUT = 20000UL;
static constexpr unsigned long RETRY_DELAY = 30000UL;
static constexpr unsigned long PORTAL_CLOSE_DELAY = 20000UL;
static const char* AP_PASSWORD = "SmartGarden123";
static DNSServer dns;
static WebServer setupServer(80);
static void registerSetupRoutes(WebServer& server);
static String savedSsid;
static String savedPassword;
static String savedDeviceId;
static MqttSettings savedMqtt;
static String candidateSsid;
static String candidatePassword;
static String candidateDeviceId;
static MqttSettings candidateMqtt;
static unsigned long configurationRevision = 0;
static unsigned long lastMqttProbe = 0;
static unsigned long setupPressedAt = 0;
static bool setupButtonHandled = false;
static String message;
static bool portalActive = false;
static bool connecting = false;
static bool pendingCredentials = false;
static bool wasConnected = false;
static bool paused = false;
static unsigned long attemptStarted = 0;
static unsigned long lastAttemptFinished = 0;
static unsigned long connectedAt = 0;

static bool validDeviceId(const String& id){
    // Kiểm tra độ dài và các ký tự được phép trong mã thiết bị.
    if(id.isEmpty() || id.length() > 32) return false;
    for(size_t i = 0; i < id.length(); ++i){
        const char c = id[i];
        if(!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
             (c >= '0' && c <= '9') || c == '-' || c == '_')) return false;
    }
    return true;
}

const String& wifi_device_id(){
    // Trả về mã thiết bị đang được sử dụng.
    return savedDeviceId;
}

const MqttSettings& wifi_mqtt_settings(){
    // Trả về cấu hình kết nối MQTT hiện tại.
    return savedMqtt;
}
unsigned long wifi_configuration_revision(){
    // Trả về số phiên bản để nhận biết cấu hình kết nối đã thay đổi.
    return configurationRevision;
}

static void startPortal(){
    // Mở điểm phát Wi-Fi và DNS phục vụ trang thiết lập trên ESP32.
    if(portalActive) return;
    WiFi.mode(WIFI_AP_STA);
    const IPAddress setupIp(192, 168, 4, 1);
    const IPAddress subnet(255, 255, 255, 0);
    if(!WiFi.softAPConfig(setupIp, setupIp, subnet)){
        Serial.println("WiFi setup IP could not be configured.");
        return;
    }
    const String name = "SmartGarden-" + WiFi.macAddress().substring(12);
    if(!WiFi.softAP(name.c_str(), AP_PASSWORD)){
        Serial.println("WiFi setup AP could not be started.");
        return;
    }
    portalActive = true;
    dns.start(53, "*", WiFi.softAPIP());
    Serial.printf("WiFi setup: %s / %s, http://%s\n", name.c_str(),
                  AP_PASSWORD, WiFi.softAPIP().toString().c_str());
}

static void beginConnection(const String& ssid, const String& password){
    // Bắt đầu kết nối Wi-Fi và ghi mốc thời gian để kiểm tra quá hạn.
    WiFi.disconnect();
    WiFi.begin(ssid.c_str(), password.c_str());
    connecting = true;
    wasConnected = false;
    attemptStarted = millis();
}

static MqttSettings initialMqtt(){
    // Lấy cấu hình MQTT từ secrets.h nếu có, nếu không thì dùng cấu hình mặc định.
#if defined(MQTT_SERVER) && defined(MQTT_PORT) && defined(MQTT_USERNAME) && defined(MQTT_PASSWORD)
    return {MQTT_SERVER, MQTT_PORT, MQTT_USERNAME, MQTT_PASSWORD};
#else
    return {"smartgarden.ap.vn", 1883, "", ""};
#endif
}

static bool loadVersionedConfig(Preferences& preferences){
    // Đọc và kiểm tra cấu hình Wi-Fi, mã thiết bị và MQTT từ NVS theo định dạng hiện tại.
    StaticJsonDocument<1024> configuration;
    if(deserializeJson(configuration, preferences.getString("config-v2", ""))) return false;
    const String deviceId = configuration["id"].as<String>();
    const String ssid = configuration["ssid"].as<String>();
    const String mqttHost = configuration["mqttHost"].as<String>();
    const unsigned int mqttPort = configuration["mqttPort"] | 0U;
    if(!validDeviceId(deviceId) || ssid.isEmpty() || mqttHost.isEmpty() || mqttPort == 0 || mqttPort > 65535){
        return false;
    }
    savedDeviceId = deviceId;
    savedSsid = ssid;
    savedPassword = configuration["wifiPassword"].as<String>();
    savedMqtt = {mqttHost, static_cast<uint16_t>(mqttPort),
                 configuration["mqttUsername"].as<String>(), configuration["mqttPassword"].as<String>()};
    return true;
}

static bool storeCandidate(){
    // Lưu bộ cấu hình Wi-Fi và MQTT đang thử vào NVS.
    StaticJsonDocument<1024> configuration;
    configuration["id"] = candidateDeviceId;
    configuration["ssid"] = candidateSsid;
    configuration["wifiPassword"] = candidatePassword;
    configuration["mqttHost"] = candidateMqtt.host;
    configuration["mqttPort"] = candidateMqtt.port;
    configuration["mqttUsername"] = candidateMqtt.username;
    configuration["mqttPassword"] = candidateMqtt.password;
    String encoded;
    if(configuration.overflowed() || serializeJson(configuration, encoded) == 0) return false;
    Preferences preferences;
    if(!preferences.begin("garden-wifi", false)) return false;
    const bool stored = preferences.putString("config-v2", encoded) == encoded.length();
    preferences.end();
    return stored;
}

void wifi_init(){
    // Nạp cấu hình đã lưu, bắt đầu kết nối và khởi tạo máy chủ web thiết lập.
    WiFi.mode(WIFI_STA);
    WiFi.persistent(false);
    WiFi.setAutoReconnect(false);
    pinMode(0, INPUT_PULLUP); // BOOT button on the ESP32 DevKit V1.
    savedMqtt = initialMqtt();
    Preferences preferences;
    if(preferences.begin("garden-wifi", true)){
        if(!loadVersionedConfig(preferences)){
            // Keep the settings saved by firmware versions before runtime MQTT configuration.
            const String configuration = preferences.getString("config", "");
            const int first = configuration.indexOf('\n');
            const int second = first > 0 ? configuration.indexOf('\n', first + 1) : -1;
            if(first > 0 && second > first + 1 &&
               validDeviceId(configuration.substring(0, first))){
                savedDeviceId = configuration.substring(0, first);
                savedSsid = configuration.substring(first + 1, second);
                savedPassword = configuration.substring(second + 1);
            } else {
                // Firmware upgrades keep the old Wi-Fi but request a Device ID.
                const String credentials = preferences.getString("credentials", "");
                const int separator = credentials.indexOf('\n');
                if(separator > 0){
                    savedSsid = credentials.substring(0, separator);
                    savedPassword = credentials.substring(separator + 1);
                }
            }
        }
        preferences.end();
    }
    if(!savedSsid.isEmpty()) beginConnection(savedSsid, savedPassword);
    if(savedSsid.isEmpty() || savedDeviceId.isEmpty()) startPortal();
    if(!savedDeviceId.isEmpty()) Serial.printf("Device ID: %s\n", savedDeviceId.c_str());
    registerSetupRoutes(setupServer);
    setupServer.begin();
    Serial.println("Wi-Fi setup web server ready; HTTP pump control is disabled.");
}

bool wifi_isConnected(){
    // Kiểm tra đã kết nối Wi-Fi và không còn đang thử bộ cấu hình mới.
    return WiFi.status() == WL_CONNECTED && !pendingCredentials;
}

void wifi_open_setup(){
    // Mở mạng thiết lập và giữ mạng này hoạt động bằng cách bật cờ tạm dừng.
    startPortal();
    if(portalActive) paused = true;
}

void wifi_disconnect(){
    // Ngắt Wi-Fi, tạm dừng kết nối lại và mở mạng thiết lập.
    paused = true;
    connecting = false;
    WiFi.disconnect();
    startPortal();
}

void wifi_reconnect(){
    // Cho phép kết nối lại Wi-Fi bằng cấu hình đã lưu.
    paused = false;
    if(!wifi_isConnected() && !connecting && !savedSsid.isEmpty()){
        beginConnection(savedSsid, savedPassword);
    }
}

static void finishSetup(bool stored, const String& error){
    // Kết thúc lần thử và cập nhật cấu hình đang dùng nếu đã lưu thành công.
    if(stored){
        savedSsid = candidateSsid;
        savedPassword = candidatePassword;
        savedDeviceId = candidateDeviceId;
        savedMqtt = candidateMqtt;
        ++configurationRevision;
        Serial.printf("Device ID: %s\n", savedDeviceId.c_str());
    }
    candidatePassword = "";
    candidateMqtt.password = "";
    pendingCredentials = false;
    connecting = false;
    wasConnected = WiFi.status() == WL_CONNECTED;
    connectedAt = millis();
    lastAttemptFinished = connectedAt;
    paused = !stored;
    message = stored ? "Đã kết nối Wi-Fi và MQTT. Mạng thiết lập sẽ tắt sau 20 giây." : error;
}

static void testCandidate(unsigned long now){
    // Thử Wi-Fi và MQTT mới; chỉ lưu cấu hình sau khi kiểm tra kết nối thành công.
    const bool connected = WiFi.status() == WL_CONNECTED;
    if(now - attemptStarted >= CONNECT_TIMEOUT){
        finishSetup(false, connected
            ? "Wi-Fi đã kết nối. Kiểm tra địa chỉ và cổng MQTT rồi thử lại."
            : "Chưa kết nối được Wi-Fi. Kiểm tra tên mạng và mật khẩu rồi thử lại.");
        if(!connected) WiFi.disconnect();
        return;
    }
    if(!connected || now - lastMqttProbe < 1500UL) return;
    lastMqttProbe = now;
    WiFiClient transport;
    if(!transport.connect(candidateMqtt.host.c_str(), candidateMqtt.port, 1000)) return;
    PubSubClient probe(transport);
    probe.setServer(candidateMqtt.host.c_str(), candidateMqtt.port);
    probe.setSocketTimeout(1);
    // Do not disconnect an existing session for this device while checking the new settings.
    const String clientId = "setup-" + String(static_cast<uint32_t>(ESP.getEfuseMac()), HEX);
    const String willTopic = "smartgarden/" + candidateDeviceId + "/status";
    const bool ok = probe.connect(clientId.c_str(),
        candidateMqtt.username.isEmpty() ? nullptr : candidateMqtt.username.c_str(),
        candidateMqtt.username.isEmpty() ? nullptr : candidateMqtt.password.c_str(),
        willTopic.c_str(), 1, true, "{\"online\":false}");
    if(ok){
        probe.disconnect();
        const bool stored = storeCandidate();
        finishSetup(stored, "Đã kết nối MQTT nhưng chưa lưu được. Vui lòng thử lại.");
    } else if(probe.state() == MQTT_CONNECT_BAD_CREDENTIALS || probe.state() == MQTT_CONNECT_UNAUTHORIZED){
        finishSetup(false, "Wi-Fi đã kết nối. Broker từ chối tài khoản MQTT. Kiểm tra Device ID và mật khẩu.");
    }
}

void wifi_update(){
    // Xử lý trang thiết lập, nút BOOT, thử cấu hình và tự kết nối lại theo thời gian.
    setupServer.handleClient();
    if(portalActive) dns.processNextRequest();
    const unsigned long now = millis();
    if(digitalRead(0) == LOW){
        if(setupPressedAt == 0) setupPressedAt = now;
        if(!setupButtonHandled && !pendingCredentials && now - setupPressedAt >= 2000UL){
            setupButtonHandled = true;
            wifi_open_setup();
        }
    } else {
        setupPressedAt = 0;
        setupButtonHandled = false;
    }
    if(pendingCredentials){
        testCandidate(now);
        return;
    }
    if(wifi_isConnected()){
        if(!wasConnected){
            wasConnected = true;
            connecting = false;
            connectedAt = now;
            message = savedDeviceId.isEmpty()
                ? "Wi-Fi đã kết nối. Nhập Device ID cùng thông tin Wi-Fi để hoàn tất thiết lập. IP thiết bị: "
                : "Wi-Fi đã kết nối. IP thiết bị trong mạng nhà: ";
            message += WiFi.localIP().toString();
            Serial.println(message);
        }
        if(portalActive && !paused && !savedDeviceId.isEmpty() &&
           now - connectedAt >= PORTAL_CLOSE_DELAY){
            dns.stop();
            WiFi.softAPdisconnect(true);
            WiFi.mode(WIFI_STA);
            portalActive = false;
        }
        return;
    }
    if(wasConnected){
        wasConnected = false;
        beginConnection(savedSsid, savedPassword);
        return;
    }
    if(connecting && now - attemptStarted >= CONNECT_TIMEOUT){
        WiFi.disconnect();
        connecting = false;
        lastAttemptFinished = now;
        message = "Chưa kết nối được. Kiểm tra tên Wi-Fi, mật khẩu và thử lại.";
        startPortal();
    }
    if(!connecting && !paused && !savedSsid.isEmpty() &&
       now - lastAttemptFinished >= RETRY_DELAY){
        beginConnection(savedSsid, savedPassword);
    }
    if(!connecting && savedSsid.isEmpty()) startPortal();
}

// Configuration is only accessible through the setup AP, not the home LAN.
static bool isSetupClient(WebServer& server){
    // Kiểm tra yêu cầu web có đi vào qua mạng Wi-Fi thiết lập của ESP32 hay không.
    return portalActive && server.client().localIP() == WiFi.softAPIP();
}

static String escapeHtml(String value){
    // Mã hóa các ký tự đặc biệt trước khi chèn giá trị vào trang HTML.
    value.replace("&", "&amp;");
    value.replace("\"", "&quot;");
    value.replace("'", "&#39;");
    value.replace("<", "&lt;");
    value.replace(">", "&gt;");
    return value;
}

static void showPage(WebServer& server, int statusCode = 200){
    // Tạo và gửi trang thiết lập với trạng thái kết nối và cấu hình đang lưu.
    if(!isSetupClient(server)){
        server.send(404, "text/plain", "Wi-Fi setup is not active on this interface.");
        return;
    }
    const bool connected = wifi_isConnected();
    const bool configured = !savedDeviceId.isEmpty();
    const bool failed = !connecting && !message.isEmpty() && (!connected || paused);
    String html = FPSTR(WIFI_SETUP_PAGE);
    html.replace("%REFRESH%", statusCode < 400 && (connecting || (connected && configured && !paused))
        ? "<meta http-equiv='refresh' content='3;url=/wifi'>" : "");
    html.replace("%TITLE%", connecting ? "Đang kết nối Wi-Fi"
        : connected && configured ? "Khu vườn đã kết nối" : "Thiết lập thiết bị");
    html.replace("%STATE%", connecting ? "busy" : failed || statusCode >= 400
        ? "error" : connected && configured ? "success" : "");
    html.replace("%MESSAGE%", connecting
        ? "Đang thử kết nối. Vui lòng chờ tối đa 20 giây…"
        : message.isEmpty() ? "Sẵn sàng kết nối với mạng Wi-Fi của bạn." : message);
    html.replace("%DISABLED%", connecting || (connected && configured && !paused && statusCode < 400)
        ? "disabled" : "");
    html.replace("%IP%", WiFi.softAPIP().toString());
    html.replace("%DEVICE_ID%", escapeHtml(savedDeviceId));
    html.replace("%SSID%", escapeHtml(savedSsid));
    html.replace("%MQTT_HOST%", escapeHtml(savedMqtt.host));
    html.replace("%MQTT_PORT%", String(savedMqtt.port));
    html.replace("%MQTT_PASSWORD_HINT%", savedMqtt.password.isEmpty()
        ? "Để trống nếu broker local không yêu cầu tài khoản."
        : "Để trống để giữ mật khẩu đã lưu khi broker và Device ID giữ nguyên.");
    server.sendHeader("Cache-Control", "no-store");
    server.send(statusCode, "text/html; charset=utf-8", html);
}

static void registerSetupRoutes(WebServer& server){
    // Đăng ký các đường dẫn web để hiển thị và tiếp nhận cấu hình mới.
    server.on("/", HTTP_GET, [&server](){ showPage(server); });
    server.on("/wifi", HTTP_GET, [&server](){ showPage(server); });
    server.on("/wifi/save", HTTP_POST, [&server](){
        if(!isSetupClient(server)){
            server.send(403, "text/plain", "Connect to the SmartGarden setup Wi-Fi first.");
            return;
        }
        if(connecting){
            server.send(409, "text/plain", "Connection in progress. Please wait and reload /wifi.");
            return;
        }
        const String ssid = server.arg("ssid");
        const String password = server.arg("password");
        const String deviceId = server.arg("deviceId");
        if(!validDeviceId(deviceId)){
            message = "Device ID cần 1–32 ký tự: chữ không dấu, số, dấu gạch ngang (-) hoặc gạch dưới (_).";
            showPage(server, 400);
            return;
        }
        if(ssid.isEmpty() || ssid.length() > 32 || ssid.indexOf('\n') >= 0 ||
           password.length() > 64 || (!password.isEmpty() && password.length() < 8)){
            message = "Tên Wi-Fi tối đa 32 byte. Mật khẩu cần 8–64 ký tự, hoặc để trống với mạng mở.";
            showPage(server, 400);
            return;
        }
        String broker = server.arg("mqttHost");
        broker.trim();
        const String portText = server.arg("mqttPort");
        const long port = portText.toInt();
        const String mqttPassword = server.arg("mqttPassword");
        bool validBroker = !broker.isEmpty() && broker.length() <= 253;
        for(size_t i = 0; i < broker.length() && validBroker; ++i){
            validBroker = isAscii(broker[i]) && (isAlphaNumeric(broker[i]) || broker[i] == '.' || broker[i] == '-');
        }
        if(!validBroker || port < 1 || port > 65535 || portText != String(port) || mqttPassword.length() > 128){
            message = "Kiểm tra tên máy chủ MQTT, cổng và độ dài mật khẩu.";
            showPage(server, 400);
            return;
        }
        candidateMqtt = {broker, static_cast<uint16_t>(port), mqttPassword.isEmpty() ? String() : deviceId, mqttPassword};
        if(mqttPassword.isEmpty() && broker == savedMqtt.host && port == savedMqtt.port &&
           (deviceId == savedDeviceId || (savedDeviceId.isEmpty() && deviceId == savedMqtt.username))){
            candidateMqtt = savedMqtt;
        }
        candidateSsid = ssid;
        candidatePassword = password;
        candidateDeviceId = deviceId;
        pendingCredentials = true;
        lastMqttProbe = millis() - 1500UL;
        paused = false;
        message = "Dang ket noi...";
        server.sendHeader("Location", "/wifi");
        server.send(303, "text/plain", "Connecting...");
        beginConnection(candidateSsid, candidatePassword);
    });
    server.onNotFound([&server](){
        if(isSetupClient(server) && !server.uri().startsWith("/api/")){
            server.sendHeader("Location", "http://" + WiFi.softAPIP().toString() + "/wifi");
            server.send(302, "text/plain", "Open Wi-Fi setup");
        } else {
            server.send(404, "application/json", "{\"error\":\"not found\"}");
        }
    });
}
