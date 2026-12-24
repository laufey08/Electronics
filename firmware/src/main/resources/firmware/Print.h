// Everything that can write text: the serial port, a display, and the classes of your own that give a write().
#pragma once
#include <WString.h>
#include <math.h>
#define DEC 10
class Print;
class Printable { public: virtual size_t printTo(Print& p) const = 0; };
class Print {
    int error;
    size_t number(unsigned long v, uint8_t base) { char b[33]; char* p = b + 32; *p = 0; if (base < 2) base = 10; do { uint8_t d = v % base; v /= base; *--p = d < 10 ? '0' + d : 'A' - 10 + d; } while (v); return write(p); }
    size_t decimal(double x, uint8_t places) {
        if (isnan(x)) return print("nan"); if (isinf(x)) return print("inf"); if (x > 4294967040.0 || x < -4294967040.0) return print("ovf");
        size_t k = 0; if (x < 0) { k += print('-'); x = -x; } double half = 0.5; for (uint8_t i = 0; i < places; i++) half /= 10; x += half; unsigned long w = (unsigned long)x; double rest = x - (double)w; k += number(w, 10);
        if (places) { k += print('.'); while (places--) { rest *= 10; uint8_t d = (uint8_t)rest; k += print((char)('0' + d)); rest -= d; } } return k;
    }
protected:
    void setWriteError(int e = 1) { error = e; }
public:
    Print() : error(0) { }
    int getWriteError() { return error; }
    void clearWriteError() { error = 0; }
    virtual size_t write(uint8_t c) = 0;
    virtual size_t write(const uint8_t* p, size_t n) { size_t k = 0; while (n--) { if (!write(*p++)) break; k++; } return k; }
    size_t write(const char* s) { return s ? write((const uint8_t*)s, strlen(s)) : 0; }
    size_t write(const char* s, size_t n) { return write((const uint8_t*)s, n); }
    virtual int availableForWrite() { return 0; }
    virtual void flush() { }
    size_t print(const __FlashStringHelper* t) { const char* p = (const char*)t; size_t k = 0; for (;;) { char c = pgm_read_byte(p++); if (!c || !write((uint8_t)c)) return k; k++; } }
    size_t print(const String& s) { return write(s.c_str(), s.length()); }
    size_t print(const char* s) { return write(s); }
    size_t print(char c) { return write((uint8_t)c); }
    size_t print(unsigned char v, int base = 10) { return print((unsigned long)v, base); }
    size_t print(int v, int base = 10) { return print((long)v, base); }
    size_t print(unsigned int v, int base = 10) { return print((unsigned long)v, base); }
    size_t print(long v, int base = 10) { if (base == 0) return write((uint8_t)v); if (base == 10 && v < 0) return print('-') + number(-v, 10); return number(v, base); }
    size_t print(unsigned long v, int base = 10) { return base == 0 ? write((uint8_t)v) : number(v, base); }
    size_t print(double v, int places = 2) { return decimal(v, places); }
    size_t print(const Printable& p) { return p.printTo(*this); }
    size_t println() { return write("\r\n"); }
    template <class T> size_t println(const T& v) { size_t k = print(v); return k + println(); }
    template <class T> size_t println(const T& v, int how) { size_t k = print(v, how); return k + println(); }
};
