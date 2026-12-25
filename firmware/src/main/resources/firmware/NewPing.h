// Distance with an HC-SR04.
#pragma once
#include <Arduino.h>
#define US_ROUNDTRIP_CM 57
#define US_ROUNDTRIP_IN 146
class NewPing {
    uint8_t trig, echo; unsigned long most;
public:
    NewPing(uint8_t t, uint8_t e, unsigned int cm = 500) : trig(t), echo(e), most((unsigned long)(cm + 1) * US_ROUNDTRIP_CM) { pinMode(trig, OUTPUT); pinMode(echo, INPUT); digitalWrite(trig, LOW); }
    unsigned int ping(unsigned int cm = 0) { if (cm) most = (unsigned long)(cm + 1) * US_ROUNDTRIP_CM; digitalWrite(trig, LOW); delayMicroseconds(4); digitalWrite(trig, HIGH); delayMicroseconds(10); digitalWrite(trig, LOW); unsigned long t = pulseIn(echo, HIGH, most + 6000); return t > most ? 0 : t; }
    unsigned long ping_cm(unsigned int cm = 0) { return convert_cm(ping(cm)); }
    unsigned long ping_in(unsigned int cm = 0) { return ping(cm) / US_ROUNDTRIP_IN; }
    static unsigned int convert_cm(unsigned int us) { return (us + US_ROUNDTRIP_CM / 2) / US_ROUNDTRIP_CM; }
    unsigned long ping_median(uint8_t n = 5) { unsigned int v[9]; if (n > 9) n = 9; uint8_t k = 0; for (uint8_t i = 0; i < n; i++) { unsigned int t = ping(); if (t) { uint8_t j = k++; while (j && v[j - 1] > t) { v[j] = v[j - 1]; j--; } v[j] = t; } delay(29); } return k ? v[k / 2] : 0; }
};
