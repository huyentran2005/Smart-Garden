#ifndef OLED_H
#define OLED_H

#include <Arduino.h>
#include <Adafruit_SH110X.h>
#include <Adafruit_GFX.h>
#include <Wire.h>

bool oled_init();
void oled_clear();
void print_info(float soiMoisture, float temp, float air, float light);
void oled_show();

#endif 