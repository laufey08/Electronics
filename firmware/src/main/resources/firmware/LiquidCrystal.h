// Text displays with an HD44780 on 4 or 8 data lines.
#pragma once
#include <Arduino.h>
#define LCD_CLEARDISPLAY 0x01
#define LCD_RETURNHOME 0x02
#define LCD_ENTRYMODESET 0x04
#define LCD_DISPLAYCONTROL 0x08
#define LCD_CURSORSHIFT 0x10
#define LCD_FUNCTIONSET 0x20
#define LCD_SETCGRAMADDR 0x40
#define LCD_SETDDRAMADDR 0x80
#define LCD_5x10DOTS 0x04
#define LCD_5x8DOTS 0x00
class LiquidCrystal : public Print {
    uint8_t rs, rw, en; uint8_t d[8]; uint8_t shown, entry, rows, row[4]; bool wide;
    void pulse() { digitalWrite(en, LOW); delayMicroseconds(1); digitalWrite(en, HIGH); delayMicroseconds(1); digitalWrite(en, LOW); delayMicroseconds(100); }
    void lines(uint8_t v, uint8_t n) { for (uint8_t i = 0; i < n; i++) digitalWrite(d[i], (v >> i) & 1); pulse(); }
    void send(uint8_t v, uint8_t data) { digitalWrite(rs, data); if (rw != 255) digitalWrite(rw, LOW); if (wide) lines(v, 8); else { lines(v >> 4, 4); lines(v, 4); } }
    void set(bool wide, uint8_t rs, uint8_t rw, uint8_t en, uint8_t d0, uint8_t d1, uint8_t d2, uint8_t d3, uint8_t d4, uint8_t d5, uint8_t d6, uint8_t d7) { this->wide = wide; this->rs = rs; this->rw = rw; this->en = en; d[0] = d0; d[1] = d1; d[2] = d2; d[3] = d3; d[4] = d4; d[5] = d5; d[6] = d6; d[7] = d7; rows = 1; }
public:
    LiquidCrystal(uint8_t rs, uint8_t en, uint8_t d4, uint8_t d5, uint8_t d6, uint8_t d7) { set(false, rs, 255, en, d4, d5, d6, d7, 0, 0, 0, 0); }
    LiquidCrystal(uint8_t rs, uint8_t rw, uint8_t en, uint8_t d4, uint8_t d5, uint8_t d6, uint8_t d7) { set(false, rs, rw, en, d4, d5, d6, d7, 0, 0, 0, 0); }
    LiquidCrystal(uint8_t rs, uint8_t en, uint8_t d0, uint8_t d1, uint8_t d2, uint8_t d3, uint8_t d4, uint8_t d5, uint8_t d6, uint8_t d7) { set(true, rs, 255, en, d0, d1, d2, d3, d4, d5, d6, d7); }
    LiquidCrystal(uint8_t rs, uint8_t rw, uint8_t en, uint8_t d0, uint8_t d1, uint8_t d2, uint8_t d3, uint8_t d4, uint8_t d5, uint8_t d6, uint8_t d7) { set(true, rs, rw, en, d0, d1, d2, d3, d4, d5, d6, d7); }
    void begin(uint8_t cols, uint8_t lines_, uint8_t dots = LCD_5x8DOTS) {
        rows = lines_; setRowOffsets(0, 0x40, cols, 0x40 + cols); pinMode(rs, OUTPUT); if (rw != 255) pinMode(rw, OUTPUT); pinMode(en, OUTPUT); for (uint8_t i = 0; i < (wide ? 8 : 4); i++) pinMode(d[i], OUTPUT);
        // The way the data sheet wakes the display, whatever state it was in.
        delay(50); digitalWrite(rs, LOW); digitalWrite(en, LOW); if (rw != 255) digitalWrite(rw, LOW); uint8_t f = LCD_FUNCTIONSET | (wide ? 0x10 : 0) | (rows > 1 ? 8 : 0) | (rows == 1 ? dots : 0);
        if (wide) { command(f); delay(5); command(f); delayMicroseconds(150); command(f); } else { lines(3, 4); delay(5); lines(3, 4); delay(5); lines(3, 4); delayMicroseconds(150); lines(2, 4); }
        command(f); shown = 4; display(); clear(); entry = 2; command(LCD_ENTRYMODESET | entry);
    }
    void setRowOffsets(int a, int b, int c, int e) { row[0] = a; row[1] = b; row[2] = c; row[3] = e; }
    void clear() { command(LCD_CLEARDISPLAY); delayMicroseconds(2000); }
    void home() { command(LCD_RETURNHOME); delayMicroseconds(2000); }
    void setCursor(uint8_t col, uint8_t r) { if (r >= rows) r = rows - 1; if (r > 3) r = 3; command(LCD_SETDDRAMADDR | (col + row[r])); }
    void noDisplay() { shown &= ~4; command(LCD_DISPLAYCONTROL | shown); }
    void display() { shown |= 4; command(LCD_DISPLAYCONTROL | shown); }
    void noCursor() { shown &= ~2; command(LCD_DISPLAYCONTROL | shown); }
    void cursor() { shown |= 2; command(LCD_DISPLAYCONTROL | shown); }
    void noBlink() { shown &= ~1; command(LCD_DISPLAYCONTROL | shown); }
    void blink() { shown |= 1; command(LCD_DISPLAYCONTROL | shown); }
    void scrollDisplayLeft() { command(LCD_CURSORSHIFT | 8); }
    void scrollDisplayRight() { command(LCD_CURSORSHIFT | 12); }
    void leftToRight() { entry |= 2; command(LCD_ENTRYMODESET | entry); }
    void rightToLeft() { entry &= ~2; command(LCD_ENTRYMODESET | entry); }
    void autoscroll() { entry |= 1; command(LCD_ENTRYMODESET | entry); }
    void noAutoscroll() { entry &= ~1; command(LCD_ENTRYMODESET | entry); }
    void createChar(uint8_t n, uint8_t* rows8) { command(LCD_SETCGRAMADDR | (n & 7) << 3); for (uint8_t i = 0; i < 8; i++) write(rows8[i]); }
    void command(uint8_t v) { send(v, LOW); }
    virtual size_t write(uint8_t v) { send(v, HIGH); return 1; }
    using Print::write;
};
