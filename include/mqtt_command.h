#ifndef MQTT_COMMAND_H
#define MQTT_COMMAND_H

#include "pump_control.h"
#include <cstddef>
#include <cstdint>
#include <string>

struct ParsedMqttCommand {
    std::string commandId;
    PumpRequest request;
    bool valid = false;
    PumpResult error = {false, "INVALID_COMMAND", "invalid command"};
};

ParsedMqttCommand parse_mqtt_command(const char* payload, size_t length, int64_t now);

#endif
