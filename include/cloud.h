#ifndef CLOUD_H
#define CLOUD_H

#include <Arduino.h>
#include <WiFi.h>

struct SensorData{
    float temp;
    float air;
    float soil;
    float light;
    bool pump;
    bool water;
};

void wifi_init();
void wifi_disconnect();
bool wifi_isConnected();
void wifi_reconnect();

bool mqtt_connect();
bool mqtt_send(const SensorData& data);

void cloud_init();
bool cloud_isConnected();
bool cloud_save_offline(const SensorData& data);
void cloud_sync();
bool cloud_has_pending();
void cloud_clear_offline();
void cloud_update();
 

#endif
