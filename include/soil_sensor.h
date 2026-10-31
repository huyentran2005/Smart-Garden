#ifndef SOIL_SENSOR_H
#define SOIL_SENSOR_H

#include <Arduino.h>

void soil_init();
int soil_read_raw();
float soil_read_percent();

#endif