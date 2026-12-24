// Stepper motors on two, four or five wires.
#pragma once
#include <Arduino.h>
class Stepper {
    int per; int at; uint8_t pins; uint8_t p[5]; unsigned long pause; unsigned long last;
    void set(int steps, uint8_t n, int a, int b, int c, int d, int e) { per = steps; at = 0; pins = n; p[0] = a; p[1] = b; p[2] = c; p[3] = d; p[4] = e; pause = 1000; last = 0; for (uint8_t i = 0; i < n; i++) pinMode(p[i], OUTPUT); }
    // One bit per wire, the first wire in the highest place.
    void coils(uint8_t s) { static const uint8_t two[] PROGMEM = {1, 3, 2, 0}; static const uint8_t four[] PROGMEM = {10, 6, 5, 9}; static const uint8_t five[] PROGMEM = {13, 9, 11, 10, 26, 18, 22, 20, 21, 5}; uint8_t v = pins == 2 ? pgm_read_byte(two + s) : pins == 4 ? pgm_read_byte(four + s) : pgm_read_byte(five + s); for (uint8_t i = 0; i < pins; i++) digitalWrite(p[i], (v >> (pins - 1 - i)) & 1); }
public:
    Stepper(int steps, int a, int b) { set(steps, 2, a, b, 0, 0, 0); }
    Stepper(int steps, int a, int b, int c, int d) { set(steps, 4, a, b, c, d, 0); }
    Stepper(int steps, int a, int b, int c, int d, int e) { set(steps, 5, a, b, c, d, e); }
    void setSpeed(long rpm) { pause = 60L * 1000L * 1000L / per / rpm; }
    void step(int n) { int left = n < 0 ? -n : n; while (left > 0) { unsigned long now = micros(); if (now - last < pause) { yield(); continue; } last = now; if (n > 0) { if (++at >= per) at = 0; } else { if (at == 0) at = per; at--; } left--; coils(at % (pins == 5 ? 10 : 4)); } }
    int version() { return 5; }
};
