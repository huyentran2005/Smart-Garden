#include "config.h"
#include "dht11.h"


static DHT dht(DHT11_PIN, DHTTYPE);

void dht_init(){
    dht.begin();
}

bool dht_read(float &temp, float &air){
    temp =  dht.readTemperature();
    air = dht.readHumidity();

    if(isnan(temp) || isnan(air)){
        Serial.println("[DHT11] Read failed!");
        return false;
    }
    return true;
}
