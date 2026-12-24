// I2C: two wires, SDA and SCL, shared by many chips.
#pragma once
#include <Arduino.h>
#ifndef BUFFER_LENGTH
#define BUFFER_LENGTH 32
#endif
#define WIRE_HAS_END 1
void __twi_begin(uint8_t address);
class TwoWire : public Stream {
public:
    uint8_t rx[BUFFER_LENGTH]; volatile uint8_t rxAt, rxCount; uint8_t tx[BUFFER_LENGTH]; volatile uint8_t txAt, txCount; uint8_t to; bool sending; volatile bool serving; unsigned long wait; bool late;
    void (*request)(); void (*receive)(int);
private:
#ifdef TWCR
    bool go(uint8_t c) { TWCR = 1 << TWINT | 1 << TWEN | c; if (!wait) { while (!(TWCR & 1 << TWINT)) { } return true; } unsigned long s = micros(); while (!(TWCR & 1 << TWINT)) if (micros() - s > wait) { late = true; TWCR = 0; return false; } return true; }
    uint8_t state() { return TWSR & 0xF8; }
    // 0 if the chip answers, 2 if nobody does, 4 for anything else, 5 when time runs out.
    uint8_t start(uint8_t a) { if (!go(1 << TWSTA)) return 5; if (state() != 0x08 && state() != 0x10) return 4; TWDR = a; if (!go(0)) return 5; uint8_t s = state(); return s == 0x18 || s == 0x40 ? 0 : s == 0x20 || s == 0x48 ? 2 : 4; }
    uint8_t put(uint8_t v) { TWDR = v; if (!go(0)) return 5; return state() == 0x28 ? 0 : state() == 0x30 ? 3 : 4; }
    bool get(uint8_t* v, bool more) { if (!go(more ? 1 << TWEA : 0)) return false; *v = TWDR; return true; }
    void stop() { TWCR = 1 << TWINT | 1 << TWEN | 1 << TWSTO; unsigned long s = micros(); while (TWCR & 1 << TWSTO) if (micros() - s > 10000) break; }
#else
    // This chip has no I2C part of its own: the two pins are moved by the program, SDA on PB0 and SCL on PB2.
    void rest() { __delay32(F_CPU / 400000L); }
    void sda(bool up) { if (up) DDRB &= ~1; else DDRB |= 1; }
    void scl(bool up) { if (up) { DDRB &= ~4; unsigned int n = 0; while (!(PINB & 4) && ++n) { } } else DDRB |= 4; rest(); }
    uint8_t byteOut(uint8_t v) { for (uint8_t i = 0; i < 8; i++) { sda(v & 128); v <<= 1; scl(true); scl(false); } sda(true); scl(true); uint8_t n = PINB & 1; scl(false); return n; }
    uint8_t start(uint8_t a) { sda(true); scl(true); if (!(PINB & 1)) return 4; sda(false); rest(); scl(false); return byteOut(a) ? 2 : 0; }
    uint8_t put(uint8_t v) { return byteOut(v) ? 3 : 0; }
    bool get(uint8_t* v, bool more) { uint8_t x = 0; sda(true); for (uint8_t i = 0; i < 8; i++) { scl(true); x = x << 1 | (PINB & 1); scl(false); } sda(!more); scl(true); scl(false); sda(true); *v = x; return true; }
    void stop() { sda(false); scl(true); sda(true); rest(); }
#endif
public:
    TwoWire() : rxAt(0), rxCount(0), txAt(0), txCount(0), sending(false), serving(false), wait(0), late(false), request(0), receive(0) { }
#ifdef TWCR
    void begin() { rxAt = rxCount = txAt = txCount = 0; digitalWrite(PIN_SDA, HIGH); digitalWrite(PIN_SCL, HIGH); TWSR = 0; setClock(100000); TWCR = 1 << TWEN; }
    void begin(uint8_t address) { begin(); serving = true; TWAR = address << 1; __twi_begin(address); }
    void begin(int address) { begin((uint8_t)address); }
    void end() { TWCR = 0; digitalWrite(PIN_SDA, LOW); digitalWrite(PIN_SCL, LOW); }
    void setClock(uint32_t hz) { long n = (long)(F_CPU / hz) - 16; TWBR = n < 0 ? 0 : n / 2 > 255 ? 255 : n / 2; }
    void onReceive(void (*f)(int)) { receive = f; }
    void onRequest(void (*f)()) { request = f; }
#else
    void begin() { rxAt = rxCount = txAt = txCount = 0; PORTB &= ~5; DDRB &= ~5; }
    void end() { }
    void setClock(uint32_t hz) { }
#endif
    void setWireTimeout(uint32_t us = 25000, bool reset = false) { wait = us; }
    bool getWireTimeoutFlag() { return late; }
    void clearWireTimeoutFlag() { late = false; }
    void beginTransmission(uint8_t address) { to = address; sending = true; txAt = txCount = 0; }
    void beginTransmission(int address) { beginTransmission((uint8_t)address); }
    uint8_t endTransmission(bool last = true) {
        if (!sending) return 4; uint8_t e = start(to << 1); for (uint8_t i = 0; !e && i < txCount; i++) e = put(tx[i]); if (e == 5) { sending = false; return e; } if (last || e) stop(); txCount = 0; sending = false; return e;
    }
    uint8_t requestFrom(uint8_t address, uint8_t n, uint8_t last = true) {
        if (n > BUFFER_LENGTH) n = BUFFER_LENGTH; rxAt = rxCount = 0; if (!n) return 0; uint8_t e = start(address << 1 | 1); if (!e) for (uint8_t i = 0; i < n; i++) { if (!get(rx + i, i + 1 < n)) return i; rxCount = i + 1; } if (e == 5) return 0; if (last || e) stop(); return rxCount;
    }
    uint8_t requestFrom(int address, int n) { return requestFrom((uint8_t)address, (uint8_t)n, (uint8_t)true); }
    uint8_t requestFrom(int address, int n, int last) { return requestFrom((uint8_t)address, (uint8_t)n, (uint8_t)last); }
    virtual size_t write(uint8_t v) { if (txCount >= BUFFER_LENGTH) { setWriteError(); return 0; } tx[txCount++] = v; return 1; }
    using Print::write;
    size_t write(int v) { return write((uint8_t)v); }
    size_t write(unsigned int v) { return write((uint8_t)v); }
    size_t write(long v) { return write((uint8_t)v); }
    size_t write(unsigned long v) { return write((uint8_t)v); }
    virtual int available() { return rxCount - rxAt; }
    virtual int read() { return rxAt < rxCount ? rx[rxAt++] : -1; }
    virtual int peek() { return rxAt < rxCount ? rx[rxAt] : -1; }
};
TwoWire Wire;
#ifdef TWCR
void __twi_begin(uint8_t address) { TWCR = 1 << TWEN | 1 << TWIE | 1 << TWEA; sei(); }
// This chip as the one that is asked.
__LIBRARY_ISR(TWI_vect, wire, __twi_begin) {
    uint8_t s = TWSR & 0xF8; uint8_t ack = 1 << TWEA;
    if (s == 0x60 || s == 0x68 || s == 0x70 || s == 0x78) { Wire.rxAt = Wire.rxCount = 0; }
    else if (s == 0x80 || s == 0x90) { if (Wire.rxCount < BUFFER_LENGTH) Wire.rx[Wire.rxCount++] = TWDR; if (Wire.rxCount == BUFFER_LENGTH) ack = 0; }
    else if (s == 0xA0) { TWCR = 1 << TWINT | 1 << TWEN | 1 << TWIE | 1 << TWEA; if (Wire.receive) Wire.receive(Wire.rxCount); return; }
    else if (s == 0xA8 || s == 0xB0) { Wire.txAt = Wire.txCount = 0; if (Wire.request) Wire.request(); if (!Wire.txCount) Wire.tx[Wire.txCount++] = 0; TWDR = Wire.tx[Wire.txAt++]; if (Wire.txAt >= Wire.txCount) ack = 0; }
    else if (s == 0xB8) { TWDR = Wire.txAt < Wire.txCount ? Wire.tx[Wire.txAt++] : 0xFF; if (Wire.txAt >= Wire.txCount) ack = 0; }
    else if (s == 0x00) { TWCR = 1 << TWINT | 1 << TWEN | 1 << TWIE | 1 << TWEA | 1 << TWSTO; return; }
    TWCR = 1 << TWINT | 1 << TWEN | 1 << TWIE | ack;
}
#endif
