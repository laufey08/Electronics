// HX711: a converter with 24 bits for load cells.
#pragma once
#include <Arduino.h>
class HX711 {
    uint8_t dout, sck, pulses; long zero; float scale;
public:
    HX711() : pulses(1), zero(0), scale(1) { }
    void begin(uint8_t d, uint8_t c, uint8_t gain = 128) { dout = d; sck = c; pinMode(sck, OUTPUT); pinMode(dout, INPUT); digitalWrite(sck, LOW); set_gain(gain); }
    bool is_ready() { return digitalRead(dout) == LOW; }
    void set_gain(uint8_t gain = 128) { pulses = gain == 64 ? 3 : gain == 32 ? 2 : 1; }
    void wait_ready(unsigned long ms = 0) { while (!is_ready()) delay(ms); }
    bool wait_ready_timeout(unsigned long most = 1000, unsigned long ms = 0) { unsigned long s = millis(); while (millis() - s < most) { if (is_ready()) return true; delay(ms); } return false; }
    long read() { wait_ready(); unsigned long v = 0; uint8_t s = SREG; cli(); for (uint8_t i = 0; i < 24; i++) { digitalWrite(sck, HIGH); v <<= 1; if (digitalRead(dout)) v |= 1; digitalWrite(sck, LOW); } for (uint8_t i = 0; i < pulses; i++) { digitalWrite(sck, HIGH); digitalWrite(sck, LOW); } SREG = s; if (v & 0x800000UL) v |= 0xFF000000UL; return (long)v; }
    long read_average(uint8_t n = 10) { long sum = 0; for (uint8_t i = 0; i < n; i++) sum += read(); return sum / n; }
    double get_value(uint8_t n = 1) { return read_average(n) - zero; }
    float get_units(uint8_t n = 1) { return get_value(n) / scale; }
    void tare(uint8_t n = 10) { zero = read_average(n); }
    void set_scale(float s = 1.f) { scale = s; }
    float get_scale() { return scale; }
    void set_offset(long o = 0) { zero = o; }
    long get_offset() { return zero; }
    void power_down() { digitalWrite(sck, LOW); digitalWrite(sck, HIGH); delayMicroseconds(70); }
    void power_up() { digitalWrite(sck, LOW); }
};
