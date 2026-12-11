#pragma once
#include <cstdio>
#include <cstdint>

unsigned long millis();
struct TestSerial {
    void println(const char*) {}
};
extern TestSerial Serial;
