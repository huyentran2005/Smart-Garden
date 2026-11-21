#ifndef PUMP_API_H
#define PUMP_API_H

enum class PumpApiCommand {
    TurnOn,
    TurnOff,
    Automatic
};

struct PumpApiResult {
    bool accepted;
    const char* message;
};

using PumpApiCommandHandler = PumpApiResult (*)(PumpApiCommand command);
using PumpApiModeProvider = const char* (*)();

void pump_api_init(
    PumpApiCommandHandler commandHandler,
    PumpApiModeProvider modeProvider
);
void pump_api_update();

#endif
