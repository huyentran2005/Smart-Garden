#include "pump_api.h"
#include "water_pump.h"
#include "secrets.h"
#include <Arduino.h>
#include <WebServer.h>
#include <WiFi.h>

#ifndef PUMP_API_KEY
#define PUMP_API_KEY ""
#endif

static WebServer server(80);
static PumpApiCommandHandler handleCommand = nullptr;
static PumpApiModeProvider provideMode = nullptr;

static bool isAuthorized(){
    const String configuredKey = PUMP_API_KEY;
    return configuredKey.isEmpty() ||
           server.header("X-API-Key") == configuredKey;
}

static String statusJson(const char* message = nullptr){
    String json = "{\"pump\":";
    json += isPumpRunning() ? "true" : "false";
    json += ",\"waterAvailable\":";
    json += isWaterAvailable() ? "true" : "false";
    json += ",\"mode\":\"";
    json += provideMode == nullptr ? "unknown" : provideMode();
    json += "\"";

    if(message != nullptr){
        json += ",\"message\":\"";
        json += message;
        json += "\"";
    }

    json += "}";
    return json;
}

static void sendJson(int statusCode, const String& body){
    server.send(statusCode, "application/json", body);
}

static bool requireAuthorization(){
    if(isAuthorized()) return true;

    sendJson(401, "{\"error\":\"unauthorized\"}");
    return false;
}

static void runCommand(PumpApiCommand command){
    if(!requireAuthorization()) return;

    if(handleCommand == nullptr){
        sendJson(503, "{\"error\":\"pump controller unavailable\"}");
        return;
    }

    const PumpApiResult result = handleCommand(command);
    sendJson(result.accepted ? 200 : 409, statusJson(result.message));
}

void pump_api_init(
    PumpApiCommandHandler commandHandler,
    PumpApiModeProvider modeProvider
){
    handleCommand = commandHandler;
    provideMode = modeProvider;

    const char* headerKeys[] = {"X-API-Key"};
    server.collectHeaders(headerKeys, 1);

    server.on("/api/pump", HTTP_GET, [](){
        if(requireAuthorization()) sendJson(200, statusJson());
    });
    server.on(
        "/api/pump/on",
        HTTP_POST,
        [](){ runCommand(PumpApiCommand::TurnOn); }
    );
    server.on(
        "/api/pump/off",
        HTTP_POST,
        [](){ runCommand(PumpApiCommand::TurnOff); }
    );
    server.on(
        "/api/pump/auto",
        HTTP_POST,
        [](){ runCommand(PumpApiCommand::Automatic); }
    );
    server.onNotFound([](){
        sendJson(404, "{\"error\":\"not found\"}");
    });

    server.begin();
    Serial.printf(
        "Pump API ready at http://%s/api/pump%s.\n",
        WiFi.localIP().toString().c_str(),
        String(PUMP_API_KEY).isEmpty() ? " (authentication disabled)" : ""
    );
}

void pump_api_update(){
    server.handleClient();
}
