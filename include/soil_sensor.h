#ifndef SOIL_SENSOR_H
#define SOIL_SENSOR_H

#include <Arduino.h>

void soil_init();
int soil_read_raw();
float soil_read_percent();
float soil_percent_from_raw(int raw);
// False when the raw value is far outside the calibrated wet/dry range,
// for example a disconnected or shorted sensor.
bool soil_raw_is_valid(int raw);

#endif