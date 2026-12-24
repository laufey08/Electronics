// Everything that text can also be read from.
#pragma once
#include <Print.h>
unsigned long millis();
enum LookaheadMode { SKIP_ALL, SKIP_NONE, SKIP_WHITESPACE };
class Stream : public Print {
protected:
    unsigned long _timeout;
    int timedRead() { unsigned long s = millis(); do { int c = read(); if (c >= 0) return c; } while (millis() - s < _timeout); return -1; }
    int timedPeek() { unsigned long s = millis(); do { int c = peek(); if (c >= 0) return c; } while (millis() - s < _timeout); return -1; }
    int nextDigit(LookaheadMode how, bool point) { for (;;) { int c = timedPeek(); if (c < 0 || c == '-' || (c >= '0' && c <= '9') || (point && c == '.')) return c; if (how == SKIP_NONE || (how == SKIP_WHITESPACE && c != ' ' && c != '\t' && c != '\r' && c != '\n')) return -1; read(); } }
public:
    Stream() : _timeout(1000) { }
    virtual int available() = 0;
    virtual int read() = 0;
    virtual int peek() = 0;
    void setTimeout(unsigned long t) { _timeout = t; }
    unsigned long getTimeout() { return _timeout; }
    bool find(const char* t) { return find(t, strlen(t)); }
    bool find(char c) { return find(&c, 1); }
    bool find(const char* t, size_t n) { size_t i = 0; while (i < n) { int c = timedRead(); if (c < 0) return false; if (c == t[i]) i++; else i = c == t[0] ? 1 : 0; } return true; }
    bool findUntil(const char* t, const char* stop) { size_t n = strlen(t), m = strlen(stop), i = 0, j = 0; if (!n) return true; for (;;) { int c = timedRead(); if (c < 0) return false; i = c == t[i] ? i + 1 : c == t[0] ? 1 : 0; if (i == n) return true; if (m) { j = c == stop[j] ? j + 1 : c == stop[0] ? 1 : 0; if (j == m) return false; } } }
    size_t readBytes(char* to, size_t n) { size_t k = 0; while (k < n) { int c = timedRead(); if (c < 0) break; to[k++] = c; } return k; }
    size_t readBytes(uint8_t* to, size_t n) { return readBytes((char*)to, n); }
    size_t readBytesUntil(char stop, char* to, size_t n) { size_t k = 0; while (k < n) { int c = timedRead(); if (c < 0 || c == stop) break; to[k++] = c; } return k; }
    String readString() { String s; for (int c = timedRead(); c >= 0; c = timedRead()) s += (char)c; return s; }
    String readStringUntil(char stop) { String s; for (int c = timedRead(); c >= 0 && c != stop; c = timedRead()) s += (char)c; return s; }
    long parseInt(LookaheadMode how = SKIP_ALL, char ignore = 1) { bool minus = false; long v = 0; int c = nextDigit(how, false); if (c < 0) return 0; do { if (c == ignore) { } else if (c == '-') minus = true; else v = v * 10 + c - '0'; read(); c = timedPeek(); } while ((c >= '0' && c <= '9') || c == ignore); return minus ? -v : v; }
    float parseFloat(LookaheadMode how = SKIP_ALL, char ignore = 1) { bool minus = false, part = false; float v = 0, f = 1; int c = nextDigit(how, true); if (c < 0) return 0; do { if (c == ignore) { } else if (c == '-') minus = true; else if (c == '.') part = true; else { v = v * 10 + (c - '0'); if (part) f *= 0.1f; } read(); c = timedPeek(); } while ((c >= '0' && c <= '9') || (c == '.' && !part) || c == ignore); v = minus ? -v : v; return part ? v * f : v; }
};
