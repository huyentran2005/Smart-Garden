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
// Feed sampled weather and UTC time; the controller applies GMT+7 itself,
// independently of the timezone configured by the MQTT clock sync.
void pump_control_sample(float temperature, float airHumidity, float light, int64_t utcSeconds);
void pump_control_update();
PumpResult pump_control_command(const PumpRequest& request);
PumpState pump_control_state();

#endif
