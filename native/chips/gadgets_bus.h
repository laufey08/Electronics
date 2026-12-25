// The three buses that the parts share: I2C, SPI and Dallas' single wire, each seen from the side of the part.
#pragma once
#include "gadget.h"

namespace bench {
/** An I2C part. SDA and SCL are its first two pins. */
class I2c : public Gadget {
public:
    I2c() { pins = {"SDA", "SCL"}; }
protected:
    int address = 0; double hold = 300e-9;                 // SDA changes a little after the clock has gone low
    virtual int own() { return address; }
    virtual void opened(bool reading, double t) { (void) reading; (void) t; }
    virtual bool written(uint8_t b, int n, double t) = 0;  // the n-th byte after the address; false: no acknowledge
    virtual uint8_t wanted(int n, double t) = 0;
    virtual void closed(double t) { (void) t; }
    virtual void other(int p, bool up, double t) { (void) p; (void) up; (void) t; }
    void started(double) override { sda = host->level(0); scl = host->level(1); state = IDLE; host->drive(0, Drive::Float); }
    void edge(int p, bool up, double t) override {
        if (p > 1) { other(p, up, t); return; }
        if (p == 0) { sda = up; if (scl) { if (!up) { state = ADDRESS; bit = 0; shift = 0; let(t); } else if (state != IDLE) { if (state != ADDRESS && state != DEAF) closed(t); state = IDLE; } } return; }
        scl = up; if (state == IDLE || state == DEAF) return;
        if (up) { if (state == READ) { if (bit == 8) more = !sda; } else if (bit < 8) shift = static_cast<uint8_t>(shift << 1 | sda); bit++; return; }
        if (bit == 0) return;
        if (state == READ) { if (bit < 8) out(t); else if (bit == 8) let(t); else { if (!more) { state = DEAF; let(t); return; } bit = 0; shift = wanted(count++, t); out(t); } return; }
        if (bit == 8) { bool ok; if (state == ADDRESS) { ok = shift >> 1 == own(); if (ok) opened(shift & 1, t); else { state = DEAF; return; } } else ok = written(shift, count++, t); acked = ok; if (ok) pull(t); return; }
        if (bit == 9) { bit = 0; if (state == ADDRESS) { count = 0; state = shift & 1 ? READ : WRITE; if (state == READ) { shift = wanted(count++, t); out(t); return; } } else if (!acked) state = DEAF; let(t); shift = 0; }
    }
private:
    enum { IDLE, ADDRESS, WRITE, READ, DEAF } state = IDLE; bool sda = true, scl = true, more = false, acked = false; int bit = 0, count = 0; uint8_t shift = 0;
    void let(double t) { later(t + hold, 0, Drive::Float); } void pull(double t) { later(t + hold, 0, Drive::Low); }
    void out(double t) { if (shift >> (7 - bit) & 1) let(t); else pull(t); }
};

/** An SPI part in mode 0: it reads on the rising clock and answers on the falling one. */
class Spi : public Gadget {
public:
    Spi() { pins = {"CS", "SCK", "MOSI", "MISO"}; }
protected:
    double delay = 30e-9; bool chosen = false;
    virtual uint8_t opened(double t) = 0;                  // the first byte to send
    virtual uint8_t swapped(uint8_t in, double t) = 0;     // a byte came in; what goes out next
    virtual void closed(double t) { (void) t; }
    virtual void other(int p, bool up, double t) { (void) p; (void) up; (void) t; }
    virtual bool speaks() const { return true; }
    void started(double t) override { cs = host->level(0); clock = host->level(1); mosi = host->level(2); chosen = !cs; bit = 0; host->drive(3, Drive::Float); if (chosen) { out = opened(t); show(t); } }
    void edge(int p, bool up, double t) override {
        if (p == 0) { cs = up; if (!up) { chosen = true; bit = 0; in = 0; out = opened(t); show(t); } else if (chosen) { chosen = false; closed(t); later(t + delay, 3, Drive::Float); } }
        else if (p == 1) { clock = up; if (!chosen) return; if (up) { in = static_cast<uint8_t>(in << 1 | mosi); if (++bit == 8) { bit = 0; out = swapped(in, t); } } else show(t); }
        else if (p == 2) mosi = up; else other(p, up, t);
    }
private:
    bool cs = true, clock = false, mosi = false; int bit = 0; uint8_t in = 0, out = 0;
    void show(double t) { if (speaks()) later(t + delay, 3, out >> (7 - bit) & 1 ? Drive::High : Drive::Low); }
};
}  // namespace bench
