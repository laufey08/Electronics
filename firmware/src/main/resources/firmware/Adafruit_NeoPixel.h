// Coloured lights with a WS2812B in each. The length of every pulse says 0 or 1, so the bits are sent by a routine that counts clock cycles.
#pragma once
#include <Arduino.h>
#define NEO_RGB 0x06
#define NEO_GRB 0x52
#define NEO_KHZ800 0x0000
class Adafruit_NeoPixel {
    uint16_t count; int16_t pin; uint8_t bright; uint8_t* dots; uint8_t r, g, b; unsigned long ended;
public:
    Adafruit_NeoPixel(uint16_t n, int16_t p = 6, uint16_t kind = NEO_GRB + NEO_KHZ800) : count(n), pin(p), bright(0), ended(0) { r = kind >> 4 & 3; g = kind >> 2 & 3; b = kind & 3; dots = (uint8_t*)calloc(n, 3); if (!dots) count = 0; }
    void begin() { pinMode(pin, OUTPUT); digitalWrite(pin, LOW); }
    bool canShow() { return micros() - ended >= 300; }
    void show() {
#if F_CPU != 16000000L
#error "These lights need a chip that runs at 16 MHz"
#endif
        if (!count) return; while (!canShow()) { } uint8_t s = SREG; cli(); __pixels(portOutputRegister(pin), dots, count * 3, digitalPinToBitMask(pin)); SREG = s; ended = micros();
    }
    void setPin(int16_t p) { pin = p; begin(); }
    void setPixelColor(uint16_t n, uint8_t red, uint8_t green, uint8_t blue) { if (n >= count) return; if (bright) { red = red * (uint16_t)bright >> 8; green = green * (uint16_t)bright >> 8; blue = blue * (uint16_t)bright >> 8; } uint8_t* p = dots + n * 3; p[r] = red; p[g] = green; p[b] = blue; }
    void setPixelColor(uint16_t n, uint32_t c) { setPixelColor(n, (uint8_t)(c >> 16), (uint8_t)(c >> 8), (uint8_t)c); }
    uint32_t getPixelColor(uint16_t n) { if (n >= count) return 0; uint8_t* p = dots + n * 3; uint8_t red = p[r], green = p[g], blue = p[b]; if (bright) { red = ((uint16_t)red << 8) / bright; green = ((uint16_t)green << 8) / bright; blue = ((uint16_t)blue << 8) / bright; } return Color(red, green, blue); }
    void setBrightness(uint8_t v) { uint8_t next = v + 1; if (next == bright) return; uint8_t old = bright - 1; uint16_t scale = old == 0 ? 0 : v == 255 ? 65535U / old : (((uint16_t)v + 1 << 8) - 1) / old; for (uint16_t i = 0; i < count * 3; i++) dots[i] = dots[i] * (uint32_t)scale >> 8; bright = next; }
    uint8_t getBrightness() { return bright - 1; }
    void clear() { memset(dots, 0, count * 3); }
    void fill(uint32_t c = 0, uint16_t first = 0, uint16_t n = 0) { uint16_t end = n ? first + n : count; if (end > count) end = count; for (uint16_t i = first; i < end; i++) setPixelColor(i, c); }
    uint16_t numPixels() { return count; }
    uint8_t* getPixels() { return dots; }
    static uint32_t Color(uint8_t red, uint8_t green, uint8_t blue) { return (uint32_t)red << 16 | (uint16_t)green << 8 | blue; }
    static uint32_t ColorHSV(uint16_t hue, uint8_t sat = 255, uint8_t val = 255) {
        uint16_t h = (hue * 1530UL + 32768UL) / 65536UL; uint8_t red, green, blue;
        if (h < 510) { blue = 0; if (h < 255) { red = 255; green = h; } else { red = 510 - h; green = 255; } } else if (h < 1020) { red = 0; if (h < 765) { green = 255; blue = h - 510; } else { green = 1020 - h; blue = 255; } } else if (h < 1530) { green = 0; if (h < 1275) { red = h - 1020; blue = 255; } else { red = 255; blue = 1530 - h; } } else { red = 255; green = blue = 0; }
        uint16_t s1 = 1 + sat; uint8_t s2 = 255 - sat; uint16_t v1 = 1 + val; return Color((((red * s1) >> 8) + s2) * (uint32_t)v1 >> 8, (((green * s1) >> 8) + s2) * (uint32_t)v1 >> 8, (((blue * s1) >> 8) + s2) * (uint32_t)v1 >> 8);
    }
    static uint32_t gamma32(uint32_t c) { return c; }
};
