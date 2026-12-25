// MAX7219: one chip lights eight digits or 64 dots, and several can follow each other on the same three wires.
#pragma once
#include <Arduino.h>
class LedControl {
    uint8_t data, clock, load, count; uint8_t rows[64];
    void send(int at, uint8_t reg, uint8_t v) { digitalWrite(load, LOW); for (int i = count - 1; i >= 0; i--) { shiftOut(data, clock, MSBFIRST, i == at ? reg : 0); shiftOut(data, clock, MSBFIRST, i == at ? v : 0); } digitalWrite(load, HIGH); }
public:
    LedControl(int dataPin, int clkPin, int csPin, int numDevices = 1) : data(dataPin), clock(clkPin), load(csPin), count(numDevices < 1 ? 1 : numDevices > 8 ? 8 : numDevices) {
        pinMode(data, OUTPUT); pinMode(clock, OUTPUT); pinMode(load, OUTPUT); digitalWrite(load, HIGH);
        for (uint8_t i = 0; i < count; i++) { send(i, 15, 0); send(i, 11, 7); send(i, 9, 0); clearDisplay(i); shutdown(i, true); }
    }
    int getDeviceCount() { return count; }
    void shutdown(int a, bool off) { if (a >= 0 && a < count) send(a, 12, off ? 0 : 1); }
    void setScanLimit(int a, int limit) { if (a >= 0 && a < count && limit >= 0 && limit < 8) send(a, 11, limit); }
    void setIntensity(int a, int v) { if (a >= 0 && a < count && v >= 0 && v < 16) send(a, 10, v); }
    void clearDisplay(int a) { if (a < 0 || a >= count) return; for (uint8_t i = 0; i < 8; i++) { rows[a * 8 + i] = 0; send(a, i + 1, 0); } }
    void setRow(int a, int row, byte v) { if (a < 0 || a >= count || row < 0 || row > 7) return; rows[a * 8 + row] = v; send(a, row + 1, v); }
    void setColumn(int a, int col, byte v) { if (col < 0 || col > 7) return; for (uint8_t r = 0; r < 8; r++) setLed(a, r, col, v >> (7 - r) & 1); }
    void setLed(int a, int row, int col, bool on) { if (a < 0 || a >= count || row < 0 || row > 7 || col < 0 || col > 7) return; uint8_t b = 128 >> col; if (on) rows[a * 8 + row] |= b; else rows[a * 8 + row] &= ~b; send(a, row + 1, rows[a * 8 + row]); }
    void setDigit(int a, int digit, byte v, bool dp) { static const uint8_t shape[] PROGMEM = {0x7E, 0x30, 0x6D, 0x79, 0x33, 0x5B, 0x5F, 0x70, 0x7F, 0x7B, 0x77, 0x1F, 0x4E, 0x3D, 0x4F, 0x47}; if (v < 16) setRow(a, digit, pgm_read_byte(shape + v) | (dp ? 128 : 0)); }
    void setChar(int a, int digit, char c, bool dp) { if (c >= '0' && c <= '9') setDigit(a, digit, c - '0', dp); else if (c >= 'a' && c <= 'f') setDigit(a, digit, c - 'a' + 10, dp); else if (c >= 'A' && c <= 'F') setDigit(a, digit, c - 'A' + 10, dp); else { uint8_t v = c == '-' ? 1 : c == '_' ? 8 : c == 'H' || c == 'h' ? 0x37 : c == 'L' || c == 'l' ? 0x0E : c == 'P' || c == 'p' ? 0x67 : 0; setRow(a, digit, v | (dp ? 128 : 0)); } }
};
