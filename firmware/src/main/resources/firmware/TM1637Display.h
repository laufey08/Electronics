// Clock displays with a TM1637: two wires, neither of them quite I2C.
#pragma once
#include <Arduino.h>
#define SEG_A 0b00000001
#define SEG_B 0b00000010
#define SEG_C 0b00000100
#define SEG_D 0b00001000
#define SEG_E 0b00010000
#define SEG_F 0b00100000
#define SEG_G 0b01000000
#define SEG_DP 0b10000000
class TM1637Display {
    uint8_t clk, dio, bright; unsigned int wait;
    void rest() { delayMicroseconds(wait); }
    // The lines are only ever pulled down or let go; the display holds them up.
    void start() { pinMode(dio, OUTPUT); rest(); }
    void stop() { pinMode(dio, OUTPUT); rest(); pinMode(clk, INPUT); rest(); pinMode(dio, INPUT); rest(); }
    bool put(uint8_t b) { for (uint8_t i = 0; i < 8; i++) { pinMode(clk, OUTPUT); rest(); pinMode(dio, b & 1 ? INPUT : OUTPUT); rest(); pinMode(clk, INPUT); rest(); b >>= 1; } pinMode(clk, OUTPUT); pinMode(dio, INPUT); rest(); pinMode(clk, INPUT); rest(); bool got = digitalRead(dio) == 0; pinMode(clk, OUTPUT); rest(); return got; }
public:
    TM1637Display(uint8_t clock, uint8_t data, unsigned int us = 100) : clk(clock), dio(data), bright(15), wait(us) { pinMode(clk, INPUT); pinMode(dio, INPUT); digitalWrite(clk, LOW); digitalWrite(dio, LOW); }
    void setBrightness(uint8_t b, bool on = true) { bright = (b & 7) | (on ? 8 : 0); }
    void setSegments(const uint8_t* s, uint8_t n = 4, uint8_t at = 0) { start(); put(0x40); stop(); start(); put(0xC0 | (at & 3)); for (uint8_t i = 0; i < n; i++) put(s[i]); stop(); start(); put(0x80 | bright); stop(); }
    void clear() { uint8_t s[4] = {0, 0, 0, 0}; setSegments(s); }
    static uint8_t encodeDigit(uint8_t d) { static const uint8_t shape[] PROGMEM = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F, 0x77, 0x7C, 0x39, 0x5E, 0x79, 0x71}; return pgm_read_byte(shape + (d & 15)); }
    void showNumberDec(int v, bool zeros = false, uint8_t n = 4, uint8_t at = 0) { showNumberDecEx(v, 0, zeros, n, at); }
    void showNumberDecEx(int v, uint8_t dots = 0, bool zeros = false, uint8_t n = 4, uint8_t at = 0) { bool minus = v < 0; number(minus ? -(unsigned int)v : v, 10, minus, dots, zeros, n, at); }
    void showNumberHexEx(uint16_t v, uint8_t dots = 0, bool zeros = false, uint8_t n = 4, uint8_t at = 0) { number(v, 16, false, dots, zeros, n, at); }
private:
    void number(unsigned int v, uint8_t base, bool minus, uint8_t dots, bool zeros, uint8_t n, uint8_t at) { uint8_t s[4]; if (n > 4) n = 4; for (int8_t i = n - 1; i >= 0; i--) { if (v || i == n - 1 || zeros) s[i] = encodeDigit(v % base); else if (minus) { s[i] = SEG_G; minus = false; } else s[i] = 0; v /= base; } for (uint8_t i = 0; i < n; i++) if (dots & 128 >> i) s[i] |= 128; setSegments(s, n, at); }
};
