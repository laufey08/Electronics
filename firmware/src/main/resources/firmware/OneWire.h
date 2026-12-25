// Dallas' single wire: power, commands and answers all on one line, told apart by how long it is held low.
#pragma once
#include <Arduino.h>
class OneWire {
    volatile uint8_t* port; uint8_t mask; uint8_t rom[8]; uint8_t lastFork; bool done;
    void low() { port[2] &= ~mask; port[1] |= mask; }
    void let() { port[1] &= ~mask; }
    bool level() { return *port & mask; }
public:
    OneWire() { }
    OneWire(uint8_t pin) { begin(pin); }
    void begin(uint8_t pin) { pinMode(pin, INPUT); mask = digitalPinToBitMask(pin); port = portInputRegister(pin); reset_search(); }
    uint8_t reset() { uint8_t n = 125; let(); while (!level()) { if (--n == 0) return 0; delayMicroseconds(2); } low(); delayMicroseconds(480); uint8_t s = SREG; cli(); let(); delayMicroseconds(70); uint8_t here = !level(); SREG = s; delayMicroseconds(410); return here; }
    void write_bit(uint8_t v) { uint8_t s = SREG; cli(); low(); if (v & 1) { delayMicroseconds(10); let(); SREG = s; delayMicroseconds(55); } else { delayMicroseconds(65); let(); SREG = s; delayMicroseconds(5); } }
    uint8_t read_bit() { uint8_t s = SREG; cli(); low(); delayMicroseconds(3); let(); delayMicroseconds(8); uint8_t v = level(); SREG = s; delayMicroseconds(53); return v; }
    void write(uint8_t v, uint8_t power = 0) { for (uint8_t i = 0; i < 8; i++) { write_bit(v); v >>= 1; } }
    void write_bytes(const uint8_t* p, uint16_t n, bool power = 0) { while (n--) write(*p++); }
    uint8_t read() { uint8_t v = 0; for (uint8_t i = 0; i < 8; i++) if (read_bit()) v |= 1 << i; return v; }
    void read_bytes(uint8_t* p, uint16_t n) { while (n--) *p++ = read(); }
    void select(const uint8_t* a) { write(0x55); for (uint8_t i = 0; i < 8; i++) write(a[i]); }
    void skip() { write(0xCC); }
    void depower() { }
    void reset_search() { lastFork = 0; done = false; memset(rom, 0, 8); }
    void target_search(uint8_t family) { reset_search(); rom[0] = family; lastFork = 64; }
    // One walk through the tree of addresses. Where parts disagree about a bit, the next walk takes the other way.
    uint8_t search(uint8_t* out, bool normal = true) {
        if (done || !reset()) { reset_search(); return 0; } uint8_t fork = 0; write(normal ? 0xF0 : 0xEC);
        for (uint8_t n = 1; n <= 64; n++) { uint8_t* p = rom + (n - 1) / 8; uint8_t b = 1 << ((n - 1) & 7); uint8_t one = read_bit(), zero = read_bit(), way; if (one && zero) { reset_search(); return 0; }
            if (one != zero) way = one; else { way = n < lastFork ? (*p & b) != 0 : n == lastFork; if (!way) fork = n; } if (way) *p |= b; else *p &= ~b; write_bit(way); }
        lastFork = fork; done = fork == 0; memcpy(out, rom, 8); return 1;
    }
    static uint8_t crc8(const uint8_t* p, uint8_t n) { uint8_t c = 0; while (n--) { uint8_t b = *p++; for (uint8_t i = 0; i < 8; i++) { uint8_t x = (c ^ b) & 1; c >>= 1; if (x) c ^= 0x8C; b >>= 1; } } return c; }
};
