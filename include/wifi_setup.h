#ifndef WIFI_SETUP_H
#define WIFI_SETUP_H

#include <Arduino.h>

void wifi_init();
void wifi_update();
void wifi_disconnect();
bool wifi_isConnected();
void wifi_reconnect();
const String& wifi_device_id();

#endif
