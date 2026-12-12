#ifndef PUMP_CONTROL_H
#define PUMP_CONTROL_H

#include <cstdint>

enum class PumpCommand { TurnOn, TurnOff, Automatic };

struct PumpRequest {
    PumpCommand command = PumpCommand::TurnOff;
    uint32_t durationSeconds = 0;
};

struct PumpResult {
    bool accepted;
    const char* code;
    const char* message;
};

struct PumpState {
    bool pump;
    bool water;
    const char* mode;
    const char* stopReason;
    uint32_t remainingSeconds;
};

void pump_control_init();
void pump_control_update();
PumpResult pump_control_command(const PumpRequest& request);
PumpState pump_control_state();

#endif
