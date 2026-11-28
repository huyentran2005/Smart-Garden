#include "config.h"
#include "soil_sensor.h"

void soil_init(){
    pinMode(SOIL_PIN, INPUT);
    analogReadResolution(12);
}


int soil_read_raw(){
    return analogRead(SOIL_PIN);
}

float soil_percent_from_raw(int raw){
    float percent = (SOIL_DRY_VALUE - raw) * 100.0f / (SOIL_DRY_VALUE - SOIL_WET_VALUE);
    return constrain(percent, 0.0f, 100.0f);
}

float soil_read_percent(){
    return soil_percent_from_raw(soil_read_raw());
}

bool soil_raw_is_valid(int raw){
    return raw >= SOIL_WET_VALUE - SOIL_RAW_MARGIN &&
           raw <= SOIL_DRY_VALUE + SOIL_RAW_MARGIN;
}