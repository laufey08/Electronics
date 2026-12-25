// DHT11 and DHT22: the chip asks by holding the line low, and forty bits come back, long or short.
#pragma once
#include <Arduino.h>
#define DHT11 11
#define DHT12 12
#define DHT21 21
#define DHT22 22
#define AM2301 21
class DHT {
    uint8_t pin, kind; uint8_t d[5]; unsigned long last; bool ok;
    // Microseconds until the line leaves this level, 0 if it takes too long.
    uint8_t length(volatile uint8_t* p, uint8_t m, uint8_t want) { uint8_t n = 0; while ((*p & m) == want) { if (++n == 0) return 0; delayMicroseconds(1); } return n; }
public:
    DHT(uint8_t p, uint8_t type, uint8_t count = 6) : pin(p), kind(type), last(0), ok(false) { }
    void begin(uint8_t us = 55) { pinMode(pin, INPUT_PULLUP); last = millis() - 2000; }
    bool read(bool force = false) {
        if (!force && millis() - last < 2000) return ok; last = millis(); ok = false; memset(d, 0, 5); pinMode(pin, INPUT_PULLUP); delay(1); pinMode(pin, OUTPUT); digitalWrite(pin, LOW); if (kind == DHT11) delay(20); else delayMicroseconds(1100);
        pinMode(pin, INPUT_PULLUP); delayMicroseconds(55); volatile uint8_t* p = portInputRegister(pin); uint8_t m = digitalPinToBitMask(pin); uint8_t s = SREG; cli();
        bool good = length(p, m, 0) && length(p, m, m); for (uint8_t i = 0; good && i < 40; i++) { uint8_t low = length(p, m, 0), high = length(p, m, m); if (!low || !high) good = false; d[i / 8] <<= 1; if (high > low) d[i / 8] |= 1; } SREG = s;
        return ok = good && (uint8_t)(d[0] + d[1] + d[2] + d[3]) == d[4];
    }
    float readTemperature(bool f = false, bool force = false) { if (!read(force)) return NAN; float t; if (kind == DHT11) t = d[2] + (d[3] & 15) * 0.1; else { t = ((d[2] & 0x7F) << 8 | d[3]) * 0.1; if (d[2] & 128) t = -t; } return f ? convertCtoF(t) : t; }
    float readHumidity(bool force = false) { if (!read(force)) return NAN; return kind == DHT11 ? d[0] + d[1] * 0.1 : (d[0] << 8 | d[1]) * 0.1; }
    float convertCtoF(float c) { return c * 1.8 + 32; }
    float convertFtoC(float f) { return (f - 32) * 0.55555; }
    float computeHeatIndex(float t, float h, bool f = true) { if (!f) t = convertCtoF(t); float x = 0.5 * (t + 61.0 + (t - 68.0) * 1.2 + h * 0.094); if (x > 79) x = -42.379 + 2.04901523 * t + 10.14333127 * h - 0.22475541 * t * h - 0.00683783 * t * t - 0.05481717 * h * h + 0.00122874 * t * t * h + 0.00085282 * t * h * h - 0.00000199 * t * t * h * h; return f ? x : convertFtoC(x); }
};
