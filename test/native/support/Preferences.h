#pragma once
#include <cstddef>
#include <cstring>
#include <map>
#include <string>
#include <vector>

// Simulated flash shared by fresh Preferences instances and simulated boots.
class Preferences {
public:
    static inline std::map<std::string, std::vector<unsigned char>> flash;
    static inline bool failWrites = false;
    bool begin(const char*, bool) { return true; }
    bool isKey(const char* key) { return flash.find(key) != flash.end(); }
    size_t getBytesLength(const char* key) { return flash[key].size(); }
    size_t getBytes(const char* key, void* out, size_t size) {
        if(flash[key].size() != size) return 0;
        std::memcpy(out, flash[key].data(), size);
        return size;
    }
    size_t putBytes(const char* key, const void* data, size_t size) {
        if(failWrites) return 0;
        const auto* bytes = static_cast<const unsigned char*>(data);
        flash[key] = std::vector<unsigned char>(bytes, bytes + size);
        return size;
    }
    unsigned getUInt(const char* key, unsigned fallback) {
        unsigned result = fallback;
        getBytes(key, &result, sizeof(result));
        return result;
    }
    size_t putUInt(const char* key, unsigned value) {
        return putBytes(key, &value, sizeof(value));
    }
};
