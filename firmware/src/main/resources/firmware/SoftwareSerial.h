// A serial port on any two pins, made by the program itself. Good up to about 57600 baud at 16 MHz.
#pragma once
#include <Arduino.h>
#define _SS_MAX_RX_BUFF 64
#define __SOFT_FIRST 120
#define __SOFT_IN 30
#define __SOFT_OUT 30
const uint8_t __changes[] PROGMEM = {__pin_changes};
void __soft_edge(); void __soft_watch(uint8_t pin, bool on);
class SoftwareSerial : public Stream {
    uint8_t rxPin, txPin, rxBit, txBit; volatile uint8_t* rxPort; volatile uint8_t* txPort; bool flip; uint16_t bitTime; uint8_t buf[_SS_MAX_RX_BUFF]; volatile uint8_t in, out; bool full;
    static uint16_t less(uint16_t t, uint16_t n) { return t > n + 8 ? t - n : 8; }
public:
    static SoftwareSerial* active;
    SoftwareSerial(uint8_t rx, uint8_t tx, bool inverse = false) : rxPin(rx), txPin(tx), flip(inverse), bitTime(0), in(0), out(0), full(false) { rxBit = digitalPinToBitMask(rx); txBit = digitalPinToBitMask(tx); rxPort = portInputRegister(rx); txPort = portOutputRegister(tx); }
    ~SoftwareSerial() { end(); }
    void begin(long baud) { digitalWrite(txPin, flip ? LOW : HIGH); pinMode(txPin, OUTPUT); pinMode(rxPin, flip ? INPUT : INPUT_PULLUP); bitTime = F_CPU / baud; listen(); }
    bool listen() { if (!bitTime || active == this) return false; if (active) active->stopListening(); full = false; in = out = 0; active = this; __soft_watch(rxPin, true); return true; }
    bool isListening() { return active == this; }
    bool stopListening() { if (active != this) return false; __soft_watch(rxPin, false); active = 0; return true; }
    void end() { stopListening(); }
    bool overflow() { bool f = full; full = false; return f; }
    void edge() {
        bool low = !(*rxPort & rxBit); if (low == flip) return; __soft_watch(rxPin, false); uint8_t v = 0; __delay32(less(bitTime + bitTime / 2, __SOFT_FIRST)); 
        for (uint8_t i = 8; i > 0; i--) { v >>= 1; if (*rxPort & rxBit) v |= 128; if (i > 1) __delay32(less(bitTime, __SOFT_IN)); } if (flip) v = ~v;
        uint8_t next = (in + 1) % _SS_MAX_RX_BUFF; if (next != out) { buf[in] = v; in = next; } else full = true; __delay32(less(bitTime, 40)); __soft_watch(rxPin, true);
    }
    virtual size_t write(uint8_t v) {
        if (!bitTime) { setWriteError(); return 0; } volatile uint8_t* p = txPort; uint8_t one = txBit, zero = ~txBit; uint16_t t = less(bitTime, __SOFT_OUT); if (flip) v = ~v; uint8_t s = SREG; cli();
        if (flip) *p |= one; else *p &= zero; __delay32(t); for (uint8_t i = 8; i > 0; i--) { if (v & 1) *p |= one; else *p &= zero; __delay32(t); v >>= 1; } if (flip) *p &= zero; else *p |= one; SREG = s; __delay32(t); return 1;
    }
    using Print::write;
    virtual int available() { return (uint8_t)(in + _SS_MAX_RX_BUFF - out) % _SS_MAX_RX_BUFF; }
    virtual int read() { if (in == out) return -1; uint8_t v = buf[out]; out = (out + 1) % _SS_MAX_RX_BUFF; return v; }
    virtual int peek() { return in == out ? -1 : buf[out]; }
    virtual void flush() { }
    operator bool() { return true; }
};
SoftwareSerial* SoftwareSerial::active = 0;
void __soft_edge() { if (SoftwareSerial::active) SoftwareSerial::active->edge(); }
#if defined(PCMSK)
void __soft_watch(uint8_t pin, bool on) { uint8_t n = pgm_read_byte(__changes + pin); if (n == 255) return; if (on) { PCMSK |= 1 << n; GIFR = 1 << PCIF; GIMSK |= 1 << PCIE; } else PCMSK &= ~(1 << n); }
__LIBRARY_ISR(PCINT0_vect, soft, __soft_watch) { __soft_edge(); }
#elif defined(PCMSK0)
void __soft_watch(uint8_t pin, bool on) { uint8_t n = pgm_read_byte(__changes + pin); if (n == 255) return; uint8_t g = n >> 3; volatile uint8_t* m = &PCMSK0 + g; uint8_t b = 1 << (n & 7); if (on) { *m |= b; PCIFR = 1 << g; PCICR |= 1 << g; } else *m &= ~b; }
__LIBRARY_ISR(PCINT0_vect, soft, __soft_watch) { __soft_edge(); }
__LIBRARY_ISR(PCINT1_vect, soft, __soft_watch) { __soft_edge(); }
__LIBRARY_ISR(PCINT2_vect, soft, __soft_watch) { __soft_edge(); }
#else
// The ATmega32A cannot watch every pin: receiving works on its interrupt pins only.
void __soft_go() { __soft_edge(); }
void __soft_watch(uint8_t pin, bool on) { int8_t n = digitalPinToInterrupt(pin); if (n < 0) return; if (on) { GIFR = n == 0 ? 0x40 : n == 1 ? 0x80 : 0x20; attachInterrupt(n, __soft_go, FALLING); } else detachInterrupt(n); }
#endif
