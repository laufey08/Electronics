// Thermometers such as the DS18B20 on a single wire.
#pragma once
#include <OneWire.h>
#define DEVICE_DISCONNECTED_C -127
#define DEVICE_DISCONNECTED_F -196.6
typedef uint8_t DeviceAddress[8];
class DallasTemperature {
    OneWire* wire; uint8_t found; uint8_t bits; bool wait;
public:
    DallasTemperature() : found(0), bits(12), wait(true) { }
    DallasTemperature(OneWire* w) : wire(w), found(0), bits(12), wait(true) { }
    void setOneWire(OneWire* w) { wire = w; }
    void begin() { found = 0; uint8_t a[8]; wire->reset_search(); while (wire->search(a)) if (OneWire::crc8(a, 7) == a[7]) found++; }
    uint8_t getDeviceCount() { return found; }
    bool getAddress(uint8_t* a, uint8_t index) { wire->reset_search(); for (uint8_t i = 0; wire->search(a); i++) if (i == index) return OneWire::crc8(a, 7) == a[7]; return false; }
    bool validAddress(const uint8_t* a) { return OneWire::crc8(a, 7) == a[7]; }
    bool isConnected(const uint8_t* a) { uint8_t p[9]; return pad(a, p); }
    void setWaitForConversion(bool w) { wait = w; }
    bool isConversionComplete() { return wire->read_bit(); }
    int16_t millisToWaitForConversion(uint8_t b) { return b == 9 ? 94 : b == 10 ? 188 : b == 11 ? 375 : 750; }
    void setResolution(uint8_t b) { bits = constrain(b, 9, 12); wire->reset(); wire->skip(); wire->write(0x4E); wire->write(0); wire->write(0); wire->write((bits - 9) << 5 | 0x1F); }
    uint8_t getResolution() { return bits; }
    void requestTemperatures() { wire->reset(); wire->skip(); wire->write(0x44); if (wait) { unsigned long s = millis(); while (!isConversionComplete() && millis() - s < millisToWaitForConversion(12)) { } } }
    bool requestTemperaturesByAddress(const uint8_t* a) { wire->reset(); wire->select(a); wire->write(0x44); if (wait) { unsigned long s = millis(); while (!isConversionComplete() && millis() - s < 750) { } } return true; }
    float getTempC(const uint8_t* a) { uint8_t p[9]; if (!pad(a, p)) return DEVICE_DISCONNECTED_C; return (int16_t)(p[1] << 8 | p[0]) * 0.0625; }
    float getTempF(const uint8_t* a) { return toFahrenheit(getTempC(a)); }
    float getTempCByIndex(uint8_t i) { uint8_t a[8]; return getAddress(a, i) ? getTempC(a) : DEVICE_DISCONNECTED_C; }
    float getTempFByIndex(uint8_t i) { return toFahrenheit(getTempCByIndex(i)); }
    static float toFahrenheit(float c) { return c * 1.8 + 32; }
private:
    bool pad(const uint8_t* a, uint8_t* p) { if (!wire->reset()) return false; wire->select(a); wire->write(0xBE); wire->read_bytes(p, 9); return OneWire::crc8(p, 8) == p[8]; }
};
