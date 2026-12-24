// SPI: a clock, one line out, one line in, and a pin per chip that says who is meant.
#pragma once
#include <Arduino.h>
#define SPI_HAS_TRANSACTION 1
#define SPI_MODE0 0x00
#define SPI_MODE1 0x04
#define SPI_MODE2 0x08
#define SPI_MODE3 0x0C
#define SPI_CLOCK_DIV4 0x00
#define SPI_CLOCK_DIV16 0x01
#define SPI_CLOCK_DIV64 0x02
#define SPI_CLOCK_DIV128 0x03
#define SPI_CLOCK_DIV2 0x04
#define SPI_CLOCK_DIV8 0x05
#define SPI_CLOCK_DIV32 0x06
class SPISettings {
public:
    uint8_t control; uint8_t twice;
    SPISettings(uint32_t hz = 4000000, uint8_t order = MSBFIRST, uint8_t mode = SPI_MODE0) {
        uint8_t k = 0; uint32_t f = F_CPU / 2; while (k < 6 && f > hz) { f >>= 1; k++; } if (k == 6) k = 7;
        // Dividers 2 4 8 16 32 64 128: the lowest bit says "twice as fast", the other two are SPR1 and SPR0.
        control = 0x50 | (order == LSBFIRST ? 0x20 : 0) | mode | k >> 1; twice = k & 1 ? 0 : 1;
    }
};
class SPIClass {
    uint8_t mode; uint8_t order;
public:
#ifdef SPCR
    void begin() { uint8_t s = SREG; cli(); if (!(*portModeRegister(PIN_SS) & digitalPinToBitMask(PIN_SS))) digitalWrite(PIN_SS, HIGH); pinMode(PIN_SS, OUTPUT); SPCR |= 0x50; pinMode(PIN_SCK, OUTPUT); pinMode(PIN_MOSI, OUTPUT); SREG = s; }
    void end() { SPCR &= ~0x40; }
    void beginTransaction(SPISettings s) { SPCR = s.control; SPSR = s.twice; }
    void endTransaction() { }
    uint8_t transfer(uint8_t v) { SPDR = v; asm volatile("nop"); while (!(SPSR & 0x80)) { } return SPDR; }
    uint16_t transfer16(uint16_t v) { if (SPCR & 0x20) { uint8_t l = transfer(v); return l | (uint16_t)transfer(v >> 8) << 8; } uint8_t h = transfer(v >> 8); return (uint16_t)h << 8 | transfer(v); }
    void setBitOrder(uint8_t order) { if (order == LSBFIRST) SPCR |= 0x20; else SPCR &= ~0x20; }
    void setDataMode(uint8_t mode) { SPCR = (SPCR & ~0x0C) | mode; }
    void setClockDivider(uint8_t d) { SPCR = (SPCR & ~3) | (d & 3); SPSR = d >> 2; }
#else
    // This chip has no SPI part of its own: PB1 is the line out, PB0 the line in, PB2 the clock.
    void begin() { mode = 0; order = MSBFIRST; DDRB = (DDRB | 6) & ~1; PORTB &= ~4; }
    void end() { }
    void beginTransaction(SPISettings s) { mode = s.control & 0x0C; order = s.control & 0x20 ? LSBFIRST : MSBFIRST; if (mode & 8) PORTB |= 4; else PORTB &= ~4; }
    void endTransaction() { }
    uint8_t transfer(uint8_t v) {
        uint8_t in = 0; for (uint8_t i = 0; i < 8; i++) {
            bool one = order == LSBFIRST ? v & 1 : (v & 128) != 0; if (order == LSBFIRST) v >>= 1; else v <<= 1; if (mode & 4) PINB = 4; if (one) PORTB |= 2; else PORTB &= ~2; if (!(mode & 4)) PINB = 4;
            else PINB = 4; if (PINB & 1) in |= order == LSBFIRST ? 1 << i : 128 >> i; if (!(mode & 4)) PINB = 4; } return in;
    }
    uint16_t transfer16(uint16_t v) { uint8_t h = transfer(v >> 8); return (uint16_t)h << 8 | transfer(v); }
    void setBitOrder(uint8_t o) { order = o; }
    void setDataMode(uint8_t m) { mode = m; if (mode & 8) PORTB |= 4; else PORTB &= ~4; }
    void setClockDivider(uint8_t d) { }
#endif
    void transfer(void* data, size_t n) { uint8_t* p = (uint8_t*)data; while (n--) { *p = transfer(*p); p++; } }
    void usingInterrupt(uint8_t n) { }
};
SPIClass SPI;
