#include "config.h"
#include "water_pump.h"

static int floatRawLevel = HIGH;
static int floatStableLevel = HIGH;
static unsigned long floatLastChangedAt = 0;

void initWaterPump(){
    digitalWrite(RELAY_PIN, RELAY_OFF_LEVEL);
    pinMode(RELAY_PIN, OUTPUT);
    pinMode(FLOAT_PIN, INPUT_PULLUP);

    floatRawLevel = digitalRead(FLOAT_PIN);
    floatStableLevel = floatRawLevel;
    floatLastChangedAt = millis();

    Serial.printf(
        "Float switch initialized: pin=%d, water=%s.\n",
        floatStableLevel,
        floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL ? "available" : "empty"
    );
}


bool isWaterAvailable(){
    const int currentLevel = digitalRead(FLOAT_PIN);

    if(currentLevel != floatRawLevel){
        floatRawLevel = currentLevel;
        floatLastChangedAt = millis();
    }

    if(floatRawLevel != floatStableLevel &&
       millis() - floatLastChangedAt >= FLOAT_DEBOUNCE_TIME){
        floatStableLevel = floatRawLevel;
        Serial.printf(
            "Float switch changed: pin=%d, water=%s.\n",
            floatStableLevel,
            floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL
                ? "available"
                : "empty"
        );
    }

    return floatStableLevel == FLOAT_WATER_AVAILABLE_LEVEL;
}

void turnOnPump(){
    if(!isWaterAvailable()){
        turnOffPump();
        return;
    }
    digitalWrite(RELAY_PIN, RELAY_ON_LEVEL);
    Serial.println("Pump turned on!");
}


void turnOffPump(){
    digitalWrite(RELAY_PIN, RELAY_OFF_LEVEL);
    Serial.println("Pump turned off!");
}

bool isPumpRunning(){
    return digitalRead(RELAY_PIN) == RELAY_ON_LEVEL;
}
