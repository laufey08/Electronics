// Keys in rows and columns: one row after the other is pulled low, and a pressed key pulls its column with it.
#pragma once
#include <Arduino.h>
#define NO_KEY '\0'
#define makeKeymap(x) ((char*)x)
typedef enum { IDLE, PRESSED, HOLD, RELEASED } KeyState;
class Keypad {
    const char* map; const byte* rows; const byte* cols; byte nr, nc; char now, seen; KeyState state; unsigned long since, looked; unsigned int settle, held; void (*tell)(char);
    char scan() { char k = NO_KEY; for (byte c = 0; c < nc; c++) pinMode(cols[c], INPUT_PULLUP); for (byte r = 0; r < nr; r++) { pinMode(rows[r], OUTPUT); digitalWrite(rows[r], LOW); delayMicroseconds(5); for (byte c = 0; c < nc; c++) if (!digitalRead(cols[c]) && !k) k = map[r * nc + c]; pinMode(rows[r], INPUT); } return k; }
    void go(KeyState s) { state = s; if (tell && now) tell(now); }
public:
    Keypad(char* keys, byte* row, byte* col, byte numRows, byte numCols) : map(keys), rows(row), cols(col), nr(numRows), nc(numCols), now(NO_KEY), seen(NO_KEY), state(IDLE), since(0), looked(0), settle(10), held(500), tell(0) { }
    // The key that has just gone down, once.
    char getKey() {
        if (millis() - looked < settle) return NO_KEY; looked = millis(); char k = scan(); if (k != seen) { seen = k; return NO_KEY; }
        if (k == now) { if (now && state == PRESSED && millis() - since > held) go(HOLD); if (!now) state = IDLE; return NO_KEY; }
        if (now) { go(RELEASED); now = NO_KEY; if (!k) return NO_KEY; } now = k; since = millis(); go(PRESSED); return k;
    }
    char waitForKey() { char k; while (!(k = getKey())) { } return k; }
    KeyState getState() { return state; }
    bool isPressed(char k) { return now == k && now; }
    void setDebounceTime(unsigned int ms) { settle = ms < 1 ? 1 : ms; }
    void setHoldTime(unsigned int ms) { held = ms; }
    void addEventListener(void (*f)(char)) { tell = f; }
};
