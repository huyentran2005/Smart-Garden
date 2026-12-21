#ifndef WIFI_SETUP_H
#define WIFI_SETUP_H

#include <Arduino.h>

struct MqttSettings {
    String host;
    uint16_t port;
    String username;
    String password;
};

void wifi_init();
void wifi_update();
void wifi_disconnect();
bool wifi_isConnected();
void wifi_reconnect();
const String& wifi_device_id();
const MqttSettings& wifi_mqtt_settings();
unsigned long wifi_configuration_revision();
void wifi_open_setup();

#endif
