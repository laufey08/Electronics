// Lines, shapes and letters for any display that can light one dot. The names are those of the well-known library; the code is BENCH's own.
#pragma once
#include <Arduino.h>
#include <font5x7.h>
class Adafruit_GFX : public Print {
protected:
    int16_t _width, _height, cursor_x, cursor_y; uint16_t textcolor, textbgcolor; uint8_t textsize_x, textsize_y, rotation; bool wrap; const int16_t WIDTH, HEIGHT;
public:
    Adafruit_GFX(int16_t w, int16_t h) : _width(w), _height(h), cursor_x(0), cursor_y(0), textcolor(0xFFFF), textbgcolor(0xFFFF), textsize_x(1), textsize_y(1), rotation(0), wrap(true), WIDTH(w), HEIGHT(h) { }
    virtual void drawPixel(int16_t x, int16_t y, uint16_t color) = 0;
    virtual void drawFastVLine(int16_t x, int16_t y, int16_t h, uint16_t c) { while (h-- > 0) drawPixel(x, y++, c); }
    virtual void drawFastHLine(int16_t x, int16_t y, int16_t w, uint16_t c) { while (w-- > 0) drawPixel(x++, y, c); }
    virtual void fillRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t c) { while (w-- > 0) drawFastVLine(x++, y, h, c); }
    virtual void fillScreen(uint16_t c) { fillRect(0, 0, _width, _height, c); }
    void drawLine(int16_t x0, int16_t y0, int16_t x1, int16_t y1, uint16_t c) {
        int16_t dx = x1 > x0 ? x1 - x0 : x0 - x1, dy = y1 > y0 ? y0 - y1 : y1 - y0, sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, e = dx + dy;
        for (;;) { drawPixel(x0, y0, c); if (x0 == x1 && y0 == y1) return; int16_t f = 2 * e; if (f >= dy) { e += dy; x0 += sx; } if (f <= dx) { e += dx; y0 += sy; } }
    }
    void drawRect(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t c) { drawFastHLine(x, y, w, c); drawFastHLine(x, y + h - 1, w, c); drawFastVLine(x, y, h, c); drawFastVLine(x + w - 1, y, h, c); }
private:
    // The eighth part of a circle, given to the four corners of a rectangle (w and h are its extra width and height).
    void corners(int16_t x, int16_t y, int16_t r, int16_t w, int16_t h, uint16_t c, bool fill) {
        int16_t a = r, b = 0, e = 1 - r;
        while (a >= b) {
            if (fill) { drawFastVLine(x + w + a, y - b, 2 * b + h + 1, c); drawFastVLine(x - a, y - b, 2 * b + h + 1, c); drawFastVLine(x + w + b, y - a, 2 * a + h + 1, c); drawFastVLine(x - b, y - a, 2 * a + h + 1, c); }
            else { drawPixel(x + w + a, y - b, c); drawPixel(x + w + b, y - a, c); drawPixel(x - a, y - b, c); drawPixel(x - b, y - a, c); drawPixel(x + w + a, y + h + b, c); drawPixel(x + w + b, y + h + a, c); drawPixel(x - a, y + h + b, c); drawPixel(x - b, y + h + a, c); }
            b++; if (e < 0) e += 2 * b + 1; else { a--; e += 2 * (b - a) + 1; }
        }
    }
public:
    void drawCircle(int16_t x, int16_t y, int16_t r, uint16_t c) { corners(x, y, r, 0, 0, c, false); }
    void fillCircle(int16_t x, int16_t y, int16_t r, uint16_t c) { corners(x, y, r, 0, 0, c, true); }
    void drawRoundRect(int16_t x, int16_t y, int16_t w, int16_t h, int16_t r, uint16_t c) { corners(x + r, y + r, r, w - 2 * r - 1, h - 2 * r - 1, c, false); drawFastHLine(x + r, y, w - 2 * r, c); drawFastHLine(x + r, y + h - 1, w - 2 * r, c); drawFastVLine(x, y + r, h - 2 * r, c); drawFastVLine(x + w - 1, y + r, h - 2 * r, c); }
    void fillRoundRect(int16_t x, int16_t y, int16_t w, int16_t h, int16_t r, uint16_t c) { corners(x + r, y + r, r, w - 2 * r - 1, h - 2 * r - 1, c, true); fillRect(x + r, y, w - 2 * r, h, c); }
    void drawTriangle(int16_t x0, int16_t y0, int16_t x1, int16_t y1, int16_t x2, int16_t y2, uint16_t c) { drawLine(x0, y0, x1, y1, c); drawLine(x1, y1, x2, y2, c); drawLine(x2, y2, x0, y0, c); }
    void fillTriangle(int16_t x0, int16_t y0, int16_t x1, int16_t y1, int16_t x2, int16_t y2, uint16_t c) {
        int16_t t; if (y0 > y1) { t = y0; y0 = y1; y1 = t; t = x0; x0 = x1; x1 = t; } if (y1 > y2) { t = y1; y1 = y2; y2 = t; t = x1; x1 = x2; x2 = t; } if (y0 > y1) { t = y0; y0 = y1; y1 = t; t = x0; x0 = x1; x1 = t; }
        for (int16_t y = y0; y <= y2; y++) { int16_t a = y2 == y0 ? x0 : x0 + (long)(x2 - x0) * (y - y0) / (y2 - y0); int16_t b = y < y1 ? x0 + (long)(x1 - x0) * (y - y0) / (y1 - y0) : y2 == y1 ? x1 : x1 + (long)(x2 - x1) * (y - y1) / (y2 - y1); if (a > b) { t = a; a = b; b = t; } drawFastHLine(a, y, b - a + 1, c); }
    }
    void drawBitmap(int16_t x, int16_t y, const uint8_t* p, int16_t w, int16_t h, uint16_t c) { for (int16_t j = 0; j < h; j++) for (int16_t i = 0; i < w; i++) if (pgm_read_byte(p + j * ((w + 7) / 8) + i / 8) & 128 >> (i & 7)) drawPixel(x + i, y + j, c); }
    void drawChar(int16_t x, int16_t y, unsigned char ch, uint16_t c, uint16_t bg, uint8_t size) { drawChar(x, y, ch, c, bg, size, size); }
    void drawChar(int16_t x, int16_t y, unsigned char ch, uint16_t c, uint16_t bg, uint8_t sx, uint8_t sy) {
        for (uint8_t i = 0; i < 6; i++) { uint8_t line = i == 5 ? 0 : ch >= 32 && ch < 127 ? pgm_read_byte(__font + (ch - 32) * 5 + i) : 0x7F;
            for (uint8_t j = 0; j < 8; j++, line >>= 1) { uint16_t k = line & 1 ? c : bg; if (!(line & 1) && bg == c) continue; if (sx == 1 && sy == 1) drawPixel(x + i, y + j, k); else fillRect(x + i * sx, y + j * sy, sx, sy, k); } }
    }
    virtual size_t write(uint8_t ch) {
        if (ch == '\n') { cursor_x = 0; cursor_y += textsize_y * 8; } else if (ch != '\r') { if (wrap && cursor_x + textsize_x * 6 > _width) { cursor_x = 0; cursor_y += textsize_y * 8; } drawChar(cursor_x, cursor_y, ch, textcolor, textbgcolor, textsize_x, textsize_y); cursor_x += textsize_x * 6; } return 1;
    }
    using Print::write;
    void getTextBounds(const char* s, int16_t x, int16_t y, int16_t* x1, int16_t* y1, uint16_t* w, uint16_t* h) { uint16_t most = 0, now = 0, lines = 1; while (*s) { char c = *s++; if (c == '\n') { lines++; now = 0; } else if (c != '\r') { now += 6 * textsize_x; if (now > most) most = now; } } *x1 = x; *y1 = y; *w = most; *h = lines * 8 * textsize_y; }
    void getTextBounds(const String& s, int16_t x, int16_t y, int16_t* x1, int16_t* y1, uint16_t* w, uint16_t* h) { getTextBounds(s.c_str(), x, y, x1, y1, w, h); }
    void setCursor(int16_t x, int16_t y) { cursor_x = x; cursor_y = y; }
    void setTextColor(uint16_t c) { textcolor = textbgcolor = c; }
    void setTextColor(uint16_t c, uint16_t bg) { textcolor = c; textbgcolor = bg; }
    void setTextSize(uint8_t s) { textsize_x = textsize_y = s ? s : 1; }
    void setTextSize(uint8_t x, uint8_t y) { textsize_x = x ? x : 1; textsize_y = y ? y : 1; }
    void setTextWrap(bool w) { wrap = w; }
    void cp437(bool x = true) { }
    virtual void setRotation(uint8_t r) { rotation = r & 3; if (rotation & 1) { _width = HEIGHT; _height = WIDTH; } else { _width = WIDTH; _height = HEIGHT; } }
    uint8_t getRotation() { return rotation; }
    int16_t width() { return _width; }
    int16_t height() { return _height; }
    int16_t getCursorX() { return cursor_x; }
    int16_t getCursorY() { return cursor_y; }
};
