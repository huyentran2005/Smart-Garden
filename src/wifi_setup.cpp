#include "wifi_setup.h"
#include "wifi_setup_page.h"
#include <Arduino.h>
#include <DNSServer.h>
#include <Preferences.h>
#include <WebServer.h>
#include <WiFi.h>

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
static String candidateSsid;
static String candidatePassword;
static String candidateDeviceId;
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
    if(id.isEmpty() || id.length() > 32) return false;
    for(size_t i = 0; i < id.length(); ++i){
        const char c = id[i];
        if(!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
             (c >= '0' && c <= '9') || c == '-' || c == '_')) return false;
    }
    return true;
}

const String& wifi_device_id(){
    return savedDeviceId;
}

static void startPortal(){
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
    WiFi.disconnect();
    WiFi.begin(ssid.c_str(), password.c_str());
    connecting = true;
    wasConnected = false;
    attemptStarted = millis();
}

void wifi_init(){
    WiFi.mode(WIFI_STA);
    WiFi.persistent(false);
    WiFi.setAutoReconnect(false);
    Preferences preferences;
    if(preferences.begin("garden-wifi", true)){
        // Commit ID, SSID and password in one NVS value to avoid mixed settings.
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
    return WiFi.status() == WL_CONNECTED;
}

void wifi_disconnect(){
    paused = true;
    connecting = false;
    WiFi.disconnect();
    startPortal();
}

void wifi_reconnect(){
    paused = false;
    if(!wifi_isConnected() && !connecting && !savedSsid.isEmpty()){
        beginConnection(savedSsid, savedPassword);
    }
}

void wifi_update(){
    setupServer.handleClient();
    if(portalActive) dns.processNextRequest();
    const unsigned long now = millis();
    if(wifi_isConnected()){
        if(!wasConnected){
            wasConnected = true;
            connecting = false;
            connectedAt = now;
            bool stored = true;
            if(pendingCredentials){
                Preferences preferences;
                stored = preferences.begin("garden-wifi", false);
                if(stored){
                    const String configuration = candidateDeviceId + "\n" +
                                                 candidateSsid + "\n" + candidatePassword;
                    stored = preferences.putString("config", configuration) == configuration.length();
                    preferences.end();
                }
                savedSsid = candidateSsid;
                savedPassword = candidatePassword;
                savedDeviceId = candidateDeviceId;
                candidatePassword = "";
                pendingCredentials = false;
                Serial.printf("Device ID: %s\n", savedDeviceId.c_str());
            }
            message = savedDeviceId.isEmpty()
                ? "Wi-Fi đã kết nối. Nhập Device ID cùng thông tin Wi-Fi để hoàn tất thiết lập. IP thiết bị: "
                : stored
                ? "Kết nối thành công! Mạng thiết lập sẽ tắt sau 20 giây. IP thiết bị trong mạng nhà: "
                : "Đã kết nối nhưng chưa lưu được thông tin. Vui lòng thử lại. IP thiết bị: ";
            message += WiFi.localIP().toString();
            Serial.println(message);
            // Leave the portal available if credentials could not be persisted.
            if(!stored) paused = true;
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
        pendingCredentials = false;
        candidatePassword = "";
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
    return portalActive && server.client().localIP() == WiFi.softAPIP();
}

static String escapeHtml(String value){
    value.replace("&", "&amp;");
    value.replace("\"", "&quot;");
    value.replace("'", "&#39;");
    value.replace("<", "&lt;");
    value.replace(">", "&gt;");
    return value;
}

static void showPage(WebServer& server, int statusCode = 200){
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
    server.sendHeader("Cache-Control", "no-store");
    server.send(statusCode, "text/html; charset=utf-8", html);
}

static void registerSetupRoutes(WebServer& server){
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
        candidateSsid = ssid;
        candidatePassword = password;
        candidateDeviceId = deviceId;
        pendingCredentials = true;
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
