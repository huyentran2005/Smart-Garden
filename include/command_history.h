#ifndef COMMAND_HISTORY_H
#define COMMAND_HISTORY_H

#include "pump_control.h"
#include <cstddef>

struct CommandRecord {
    char deviceId[33] = {};
    char commandId[65] = {};
    bool accepted = false;
    char code[32] = {};
    char message[96] = {};
};

void command_history_init();
const CommandRecord* command_history_find(const char* deviceId, const char* commandId);
bool command_history_reserve(const char* deviceId, const char* commandId);
void command_history_complete(const char* deviceId, const char* commandId, const PumpResult& result);

#endif
