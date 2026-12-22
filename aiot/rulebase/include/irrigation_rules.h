#ifndef IRRIGATION_RULES_H
#define IRRIGATION_RULES_H

// Rule base for automatic watering of the tomato pot.
//
// This module is pure logic: it does not touch pins, timers or Arduino APIs,
// so it can be unit tested on the host (see aiot/rulebase/test). pump_control.cpp
// applies these rules and is the only owner of pump commands and pulses.
//
// The full rule table is documented in docs/irrigation-rules.md.

enum class IrrigationRule {
    NoWater,          // R1: water tank is empty
    SoilSensorFault,  // R2: soil sensor reading is out of range
    DailyLimit,       // R3: daily water budget is used up
    TooWet,           // R6: S >= SOIL_WET_PERCENT
    Adequate,         // R7, R9: soil has enough water
    HotOrBright,      // R8: slightly dry, hot or bright -> level A
    NightHold,        // R10: wait for the morning
    Dry,              // R11: S_CRIT <= S < S_DRY -> level B
    Critical          // R12: S < S_CRIT -> level C
};

struct IrrigationInputs {
    float soilPercent;    // calibrated soil moisture, 0-100 %
    bool soilValid;       // false when the raw soil reading is out of range
    float temperature;    // deg C, NAN when the DHT11 read failed
    float airHumidity;    // %, NAN when the DHT11 read failed
    float light;          // lux, negative when the BH1750 read failed
    bool waterAvailable;  // float switch reports water in the tank
    bool isNight;         // false when the time of day is unknown
    float usedTodayMl;    // water already pumped today
};

struct IrrigationDecision {
    bool water;           // true: start an irrigation session
    IrrigationRule rule;  // the rule that matched
    float volumeMl;       // total water for the session, 0 when water == false
    float factor;         // combined weather factor used for volumeMl
};

// Weather factors (rule table 3). A failed sensor gives a factor of 1.0.
float irrigation_temperature_factor(float temperature);
float irrigation_humidity_factor(float airHumidity);
float irrigation_light_factor(float light);
// Product of the three factors, clamped to
// [IRRIGATION_FACTOR_MIN, IRRIGATION_FACTOR_MAX].
float irrigation_weather_factor(float temperature, float airHumidity, float light);

// Applies the decision rules (rule table 1) and computes the session volume.
IrrigationDecision irrigation_evaluate(const IrrigationInputs& inputs);

// Volume of the next pulse in a session. Returns 0 when the session is done:
// the target volume is delivered or the daily budget is used up.
float irrigation_next_pulse_ml(float targetMl, float deliveredMl, float usedTodayMl);

// Conversions between pump run time and volume, using PUMP_FLOW_ML_PER_SEC.
unsigned long irrigation_pulse_duration_ms(float volumeMl);
float irrigation_volume_ml(unsigned long runTimeMs);

// R4: true when enough water was delivered but the soil moisture barely rose.
// This points to a loose hose, a leak, or a soil sensor out of the soil.
bool irrigation_no_response(float deliveredMl, float soilAtStart, float soilNow);

const char* irrigation_rule_name(IrrigationRule rule);

#endif
