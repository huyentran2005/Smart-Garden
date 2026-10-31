#ifndef DHT11_H
#define DHT11_H

#include<Arduino.h>
#include <DHT.h>

void dht_init();
bool dht_read(float &temp, float &air);

#endif