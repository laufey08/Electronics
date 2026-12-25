// Text displays with the usual I2C board on the back: a PCF8574 moves the lines of the display.
#pragma once
#include <Wire.h>
#include <LiquidCrystal.h>
class LiquidCrystal_I2C : public Print {
    uint8_t at, columns, rows, shown, entry, light;
    void out(uint8_t v) { Wire.beginTransmission(at); Wire.write((uint8_t)(v | light)); Wire.endTransmission(); }
    void half(uint8_t v) { Wire.beginTransmission(at); Wire.write((uint8_t)(v | light | 4)); Wire.write((uint8_t)(v | light)); Wire.endTransmission(); }
    void send(uint8_t v, uint8_t data) { half((v & 0xF0) | data); half(v << 4 | data); }
public:
    LiquidCrystal_I2C(uint8_t address, uint8_t cols, uint8_t lines) : at(address), columns(cols), rows(lines), light(0) { }
    void begin() {
        Wire.begin(); delay(50); out(0); half(0x30); delay(5); half(0x30); delay(5); half(0x30); delayMicroseconds(150); half(0x20);
        command(0x20 | (rows > 1 ? 8 : 0)); shown = 4; display(); clear(); entry = 2; command(4 | entry); home();
    }
    void begin(uint8_t cols, uint8_t lines) { columns = cols; rows = lines; begin(); }
    void init() { begin(); }
    void clear() { command(1); delay(2); }
    void home() { command(2); delay(2); }
    void setCursor(uint8_t col, uint8_t row) { if (row >= rows) row = rows - 1; command(0x80 | (col + (row & 1 ? 0x40 : 0) + (row & 2 ? columns : 0))); }
    void noDisplay() { shown &= ~4; command(8 | shown); }
    void display() { shown |= 4; command(8 | shown); }
    void noCursor() { shown &= ~2; command(8 | shown); }
    void cursor() { shown |= 2; command(8 | shown); }
    void noBlink() { shown &= ~1; command(8 | shown); }
    void blink() { shown |= 1; command(8 | shown); }
    void scrollDisplayLeft() { command(0x18); }
    void scrollDisplayRight() { command(0x1C); }
    void autoscroll() { entry |= 1; command(4 | entry); }
    void noAutoscroll() { entry &= ~1; command(4 | entry); }
    void leftToRight() { entry |= 2; command(4 | entry); }
    void rightToLeft() { entry &= ~2; command(4 | entry); }
    void backlight() { light = 8; out(0); }
    void noBacklight() { light = 0; out(0); }
    void setBacklight(uint8_t on) { if (on) backlight(); else noBacklight(); }
    void createChar(uint8_t n, uint8_t* shape) { command(0x40 | (n & 7) << 3); for (uint8_t i = 0; i < 8; i++) write(shape[i]); }
    void command(uint8_t v) { send(v, 0); }
    virtual size_t write(uint8_t v) { send(v, 1); return 1; }
    using Print::write;
};
