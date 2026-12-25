// OLED displays with an SSD1306 on I2C. The picture is kept in the memory of the chip (128 x 64 dots take 1 kB) and sent with display().
#pragma once
#include <Wire.h>
#include <Adafruit_GFX.h>
#define SSD1306_BLACK 0
#define SSD1306_WHITE 1
#define SSD1306_INVERSE 2
#define BLACK SSD1306_BLACK
#define WHITE SSD1306_WHITE
#define INVERSE SSD1306_INVERSE
#define SSD1306_EXTERNALVCC 0x01
#define SSD1306_SWITCHCAPVCC 0x02
#ifndef __OLED_DOTS
#define __OLED_DOTS 8192
#endif
class Adafruit_SSD1306 : public Adafruit_GFX {
    uint8_t dots[__OLED_DOTS / 8]; uint8_t address; TwoWire* wire;
public:
    Adafruit_SSD1306(uint8_t w, uint8_t h, TwoWire* t = &Wire, int8_t reset = -1, uint32_t during = 400000UL, uint32_t after = 100000UL) : Adafruit_GFX(w, h), wire(t) { }
    void ssd1306_command(uint8_t c) { wire->beginTransmission(address); wire->write((uint8_t)0); wire->write(c); wire->endTransmission(); }
    bool begin(uint8_t vcc = SSD1306_SWITCHCAPVCC, uint8_t a = 0x3C, bool reset = true, bool start = true) {
        address = a; if (start) wire->begin(); wire->beginTransmission(a); if (wire->endTransmission()) return false; wire->setClock(400000UL); clearDisplay();
        static const uint8_t first[] PROGMEM = {0xAE, 0xD5, 0x80, 0xA8, 0x3F, 0xD3, 0, 0x40, 0x8D, 0x14, 0x20, 0, 0xA1, 0xC8, 0xDA, 0x12, 0x81, 0xCF, 0xD9, 0xF1, 0xDB, 0x40, 0xA4, 0xA6, 0xAF};
        for (uint8_t i = 0; i < sizeof(first); i++) { uint8_t c = pgm_read_byte(first + i); if (i == 4) c = HEIGHT - 1; if (i == 15 && HEIGHT == 32) c = 2; if (i == 9 && vcc == SSD1306_EXTERNALVCC) c = 0x10; ssd1306_command(c); }
        return true;
    }
    void clearDisplay() { memset(dots, 0, WIDTH * (HEIGHT / 8)); }
    void display() {
        ssd1306_command(0x21); ssd1306_command(0); ssd1306_command(WIDTH - 1); ssd1306_command(0x22); ssd1306_command(0); ssd1306_command(HEIGHT / 8 - 1);
        const uint8_t* p = dots; for (uint16_t n = WIDTH * (HEIGHT / 8); n; ) { wire->beginTransmission(address); wire->write((uint8_t)0x40); for (uint8_t i = 0; i < 31 && n; i++, n--) wire->write(*p++); wire->endTransmission(); }
    }
    virtual void drawPixel(int16_t x, int16_t y, uint16_t c) {
        if (x < 0 || y < 0 || x >= _width || y >= _height) return; int16_t t; if (rotation & 1) { t = x; x = y; y = t; } if (rotation == 1 || rotation == 2) x = WIDTH - 1 - x; if (rotation & 2) y = HEIGHT - 1 - y;
        uint8_t* p = dots + x + (y / 8) * WIDTH; uint8_t b = 1 << (y & 7); if (c == SSD1306_WHITE) *p |= b; else if (c == SSD1306_BLACK) *p &= ~b; else *p ^= b;
    }
    bool getPixel(int16_t x, int16_t y) { return x >= 0 && y >= 0 && x < WIDTH && y < HEIGHT && dots[x + (y / 8) * WIDTH] >> (y & 7) & 1; }
    uint8_t* getBuffer() { return dots; }
    void invertDisplay(bool i) { ssd1306_command(i ? 0xA7 : 0xA6); }
    void dim(bool d) { ssd1306_command(0x81); ssd1306_command(d ? 0 : 0xCF); }
};
