#ifndef WATER_PUMP_H
#define WATER_PUMP_H

#include <Arduino.h>

void initWaterPump();
void turnOnPump();
void turnOffPump();
bool isPumpRunning();
bool isWaterAvailable();

#endif