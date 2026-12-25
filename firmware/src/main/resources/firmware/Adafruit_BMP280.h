// BMP280: air pressure and temperature on I2C. The raw numbers are corrected with the figures each chip carries, by the formulas of its datasheet.
#pragma once
#include <Wire.h>
#define BMP280_ADDRESS 0x77
#define BMP280_ADDRESS_ALT 0x76
#define BMP280_CHIPID 0x58
class Adafruit_BMP280 {
    TwoWire* wire; uint8_t at; uint16_t t1, p1; int16_t t2, t3, p2, p3, p4, p5, p6, p7, p8, p9; int32_t fine;
    void put(uint8_t r, uint8_t v) { wire->beginTransmission(at); wire->write(r); wire->write(v); wire->endTransmission(); }
    void get(uint8_t r, uint8_t* p, uint8_t n) { wire->beginTransmission(at); wire->write(r); wire->endTransmission(); wire->requestFrom(at, n); while (n--) *p++ = wire->read(); }
    int32_t raw(uint8_t r) { uint8_t b[3]; get(r, b, 3); return ((uint32_t)b[0] << 16 | (uint16_t)b[1] << 8 | b[2]) >> 4; }
public:
    enum sensor_mode { MODE_SLEEP = 0, MODE_FORCED = 1, MODE_NORMAL = 3 };
    enum sensor_sampling { SAMPLING_NONE = 0, SAMPLING_X1 = 1, SAMPLING_X2 = 2, SAMPLING_X4 = 3, SAMPLING_X8 = 4, SAMPLING_X16 = 5 };
    enum sensor_filter { FILTER_OFF = 0, FILTER_X2 = 1, FILTER_X4 = 2, FILTER_X8 = 3, FILTER_X16 = 4 };
    enum standby_duration { STANDBY_MS_1 = 0, STANDBY_MS_63 = 1, STANDBY_MS_125 = 2, STANDBY_MS_250 = 3, STANDBY_MS_500 = 4, STANDBY_MS_1000 = 5, STANDBY_MS_2000 = 6, STANDBY_MS_4000 = 7 };
    Adafruit_BMP280(TwoWire* w = &Wire) : wire(w) { }
    uint8_t sensorID() { uint8_t id; get(0xD0, &id, 1); return id; }
    bool begin(uint8_t address = BMP280_ADDRESS, uint8_t id = BMP280_CHIPID) {
        at = address; wire->begin(); if (sensorID() != id) return false; uint8_t b[24]; get(0x88, b, 24); int16_t* p = (int16_t*)b;
        t1 = p[0]; t2 = p[1]; t3 = p[2]; p1 = p[3]; p2 = p[4]; p3 = p[5]; p4 = p[6]; p5 = p[7]; p6 = p[8]; p7 = p[9]; p8 = p[10]; p9 = p[11]; setSampling(); delay(100); return true;
    }
    void setSampling(uint8_t mode = MODE_NORMAL, uint8_t temp = SAMPLING_X16, uint8_t press = SAMPLING_X16, uint8_t filter = FILTER_OFF, uint8_t wait = STANDBY_MS_1) { put(0xF5, wait << 5 | filter << 2); put(0xF4, temp << 5 | press << 2 | mode); }
    bool takeForcedMeasurement() { uint8_t c; get(0xF4, &c, 1); put(0xF4, (c & 0xFC) | 1); unsigned long s = millis(); do { delay(1); get(0xF3, &c, 1); if (millis() - s > 2000) return false; } while (c & 8); return true; }
    uint8_t getStatus() { uint8_t c; get(0xF3, &c, 1); return c; }
    float readTemperature() { int32_t a = raw(0xFA); int32_t x = ((a >> 3) - ((int32_t)t1 << 1)) * t2 >> 11; int32_t y = (a >> 4) - (int32_t)t1; y = ((y * y >> 12) * t3) >> 14; fine = x + y; return ((fine * 5 + 128) >> 8) / 100.0; }
    float readPressure() {
        readTemperature(); int32_t a = raw(0xF7); int64_t x = (int64_t)fine - 128000, y = x * x * (int64_t)p6; y += (x * (int64_t)p5) << 17; y += (int64_t)p4 << 35; x = (x * x * (int64_t)p3 >> 8) + ((x * (int64_t)p2) << 12); x = (((int64_t)1 << 47) + x) * (int64_t)p1 >> 33; if (x == 0) return 0;
        int64_t p = 1048576 - a; p = ((p << 31) - y) * 3125 / x; x = (int64_t)p9 * (p >> 13) * (p >> 13) >> 25; y = (int64_t)p8 * p >> 19; p = ((p + x + y) >> 8) + ((int64_t)p7 << 4); return (float)p / 256;
    }
    float readAltitude(float sea = 1013.25) { return 44330 * (1.0 - pow(readPressure() / 100 / sea, 0.1903)); }
};
