// Host-side unit tests for the irrigation rule base.
//
// These tests do not need the ESP32 or PlatformIO. From the repo root, run:
//   g++ -std=c++17 -Iinclude -Iaiot/rulebase/include aiot/rulebase/test/test_irrigation_rules.cpp aiot/rulebase/src/irrigation_rules.cpp -o test_irrigation_rules
//   ./test_irrigation_rules
//
// Expected values assume the default constants in include/config.h
// (10 L pot, 20 ml/s pump, 3000 ml daily limit). Update them if you change
// those constants.

#include "irrigation_rules.h"

#include <cmath>
#include <cstdio>

static int failures = 0;
static int checks = 0;

static void checkTrue(bool condition, const char* what, int line){
    ++checks;
    if(!condition){
        ++failures;
        std::printf("FAIL line %d: %s\n", line, what);
    }
}

static void checkNear(float actual, float expected, const char* what, int line){
    ++checks;
    if(std::fabs(actual - expected) > 0.01f){
        ++failures;
        std::printf("FAIL line %d: %s (expected %.3f, got %.3f)\n",
                    line, what, expected, actual);
    }
}

#define CHECK(cond) checkTrue((cond), #cond, __LINE__)
#define CHECK_NEAR(actual, expected) checkNear((actual), (expected), #actual, __LINE__)

// Mild weather: every weather factor is 1.0.
static IrrigationInputs mild(float soil){
    IrrigationInputs in;
    in.soilPercent = soil;
    in.soilValid = true;
    in.temperature = 22.0f;
    in.airHumidity = 65.0f;
    in.light = 20000.0f;
    in.waterAvailable = true;
    in.isNight = false;
    in.usedTodayMl = 0.0f;
    return in;
}

static void testSafetyRules(){
    IrrigationInputs in = mild(20.0f);
    in.waterAvailable = false;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::NoWater);

    in = mild(20.0f);
    in.soilValid = false;
    d = irrigation_evaluate(in);
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::SoilSensorFault);

    in = mild(20.0f);
    in.usedTodayMl = 3000.0f;
    d = irrigation_evaluate(in);
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::DailyLimit);

    // Less than one minimum pulse left today also counts as the limit.
    in.usedTodayMl = 2995.0f;
    d = irrigation_evaluate(in);
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::DailyLimit);
}

static void testSoilBands(){
    IrrigationDecision d = irrigation_evaluate(mild(80.0f));
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::TooWet);

    d = irrigation_evaluate(mild(75.0f));
    CHECK(d.rule == IrrigationRule::TooWet);

    d = irrigation_evaluate(mild(70.0f));
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::Adequate);

    d = irrigation_evaluate(mild(65.0f));
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::Adequate);

    // Between dry and target in mild weather: still enough water.
    d = irrigation_evaluate(mild(50.0f));
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::Adequate);

    d = irrigation_evaluate(mild(45.0f));
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::Adequate);

    d = irrigation_evaluate(mild(40.0f));
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::Dry);
    CHECK_NEAR(d.volumeMl, 300.0f);
    CHECK_NEAR(d.factor, 1.0f);

    d = irrigation_evaluate(mild(30.0f));
    CHECK(d.rule == IrrigationRule::Dry);

    d = irrigation_evaluate(mild(25.0f));
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::Critical);
    CHECK_NEAR(d.volumeMl, 500.0f);
}

static void testHotOrBright(){
    IrrigationInputs in = mild(50.0f);
    in.temperature = 31.0f;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::HotOrBright);
    CHECK_NEAR(d.volumeMl, 150.0f * 1.4f);

    in = mild(50.0f);
    in.light = 45000.0f;
    d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::HotOrBright);
    CHECK_NEAR(d.volumeMl, 150.0f * 1.2f);
}

static void testNight(){
    IrrigationInputs in = mild(40.0f);
    in.isNight = true;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(!d.water);
    CHECK(d.rule == IrrigationRule::NightHold);

    // Critical soil overrides the night hold.
    in = mild(25.0f);
    in.isNight = true;
    d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::Critical);
}

static void testWeatherFactors(){
    CHECK_NEAR(irrigation_temperature_factor(10.0f), 0.6f);
    CHECK_NEAR(irrigation_temperature_factor(20.0f), 1.0f);
    CHECK_NEAR(irrigation_temperature_factor(27.0f), 1.2f);
    CHECK_NEAR(irrigation_temperature_factor(32.0f), 1.4f);
    CHECK_NEAR(irrigation_temperature_factor(36.0f), 1.5f);
    CHECK_NEAR(irrigation_temperature_factor(NAN), 1.0f);

    CHECK_NEAR(irrigation_humidity_factor(40.0f), 1.2f);
    CHECK_NEAR(irrigation_humidity_factor(65.0f), 1.0f);
    CHECK_NEAR(irrigation_humidity_factor(90.0f), 0.8f);
    CHECK_NEAR(irrigation_humidity_factor(NAN), 1.0f);

    CHECK_NEAR(irrigation_light_factor(5000.0f), 0.8f);
    CHECK_NEAR(irrigation_light_factor(20000.0f), 1.0f);
    CHECK_NEAR(irrigation_light_factor(50000.0f), 1.2f);
    CHECK_NEAR(irrigation_light_factor(-1.0f), 1.0f);

    // Cold, humid and dark: 0.6 * 0.8 * 0.8 = 0.384, clamped to 0.5.
    CHECK_NEAR(irrigation_weather_factor(10.0f, 90.0f, 5000.0f), 0.5f);
    // Very hot, dry and bright: 1.5 * 1.2 * 1.2 = 2.16, clamped to 1.8.
    CHECK_NEAR(irrigation_weather_factor(36.0f, 40.0f, 50000.0f), 1.8f);
}

static void testWorkedExample(){
    // Example from the rule table: S=35, T=31, H=55, L=45k.
    IrrigationInputs in = mild(35.0f);
    in.temperature = 31.0f;
    in.airHumidity = 55.0f;
    in.light = 45000.0f;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK(d.rule == IrrigationRule::Dry);
    CHECK_NEAR(d.factor, 1.68f);
    CHECK_NEAR(d.volumeMl, 504.0f);
}

static void testFailedWeatherSensors(){
    IrrigationInputs in = mild(40.0f);
    in.temperature = NAN;
    in.airHumidity = NAN;
    in.light = -1.0f;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK_NEAR(d.factor, 1.0f);
    CHECK_NEAR(d.volumeMl, 300.0f);
}

static void testDailyCapOnVolume(){
    IrrigationInputs in = mild(25.0f);
    in.usedTodayMl = 2800.0f;
    IrrigationDecision d = irrigation_evaluate(in);
    CHECK(d.water);
    CHECK_NEAR(d.volumeMl, 200.0f);
}

static void testPulses(){
    CHECK_NEAR(irrigation_next_pulse_ml(504.0f, 0.0f, 0.0f), 150.0f);
    CHECK_NEAR(irrigation_next_pulse_ml(504.0f, 450.0f, 0.0f), 54.0f);
    // Only 4 ml left: below the minimum pulse, so the session is done.
    CHECK_NEAR(irrigation_next_pulse_ml(504.0f, 500.0f, 0.0f), 0.0f);
    // Daily limit leaves 50 ml.
    CHECK_NEAR(irrigation_next_pulse_ml(504.0f, 0.0f, 2950.0f), 50.0f);

    CHECK(irrigation_pulse_duration_ms(150.0f) == 7500UL);
    CHECK(irrigation_pulse_duration_ms(54.0f) == 2700UL);
    CHECK(irrigation_volume_ml(7500UL) > 149.9f);
    CHECK(irrigation_volume_ml(7500UL) < 150.1f);
}

static void testNoResponse(){
    CHECK(irrigation_no_response(300.0f, 30.0f, 32.0f));
    CHECK(!irrigation_no_response(300.0f, 30.0f, 34.0f));
    // Not enough water delivered yet to judge.
    CHECK(!irrigation_no_response(150.0f, 30.0f, 30.0f));
}

int main(){
    testSafetyRules();
    testSoilBands();
    testHotOrBright();
    testNight();
    testWeatherFactors();
    testWorkedExample();
    testFailedWeatherSensors();
    testDailyCapOnVolume();
    testPulses();
    testNoResponse();

    std::printf("%d/%d checks passed\n", checks - failures, checks);
    return failures == 0 ? 0 : 1;
}
