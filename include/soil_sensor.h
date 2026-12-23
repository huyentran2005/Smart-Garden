#ifndef SOIL_SENSOR_H
#define SOIL_SENSOR_H

#include <Arduino.h>

void soil_init();
int soil_read_raw();
float soil_read_percent();
float soil_percent_from_raw(int raw);
// Checks the configured raw limits, independently of wet/dry calibration.
// Full-range limits do not detect a disconnected or shorted sensor.
bool soil_raw_is_valid(int raw);

#endif
