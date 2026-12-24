// Text that grows as needed. Its characters live in the free memory (malloc).
#pragma once
#include <stdlib.h>
#include <string.h>
#include <avr/pgmspace.h>
class String {
    char* s; unsigned int room; unsigned int n;
    void clean() { s = 0; room = 0; n = 0; }
    bool grow(unsigned int size) { if (s && room >= size) return true; char* p = (char*)realloc(s, size + 1); if (!p) return false; if (!s) p[0] = 0; s = p; room = size; return true; }
    String& copy(const char* t, unsigned int size) { if (!grow(size)) { drop(); return *this; } n = size; memmove(s, t, size); s[size] = 0; return *this; }
    void drop() { free(s); clean(); }
public:
    String(const char* t = "") { clean(); if (t) copy(t, strlen(t)); }
    String(const String& t) { clean(); *this = t; }
    String(const __FlashStringHelper* t) { clean(); *this = t; }
    explicit String(char c) { clean(); char b[2] = {c, 0}; copy(b, 1); }
    explicit String(unsigned char v, unsigned char base = 10) { clean(); char b[9]; utoa(v, b, base); copy(b, strlen(b)); }
    explicit String(int v, unsigned char base = 10) { clean(); char b[18]; itoa(v, b, base); copy(b, strlen(b)); }
    explicit String(unsigned int v, unsigned char base = 10) { clean(); char b[17]; utoa(v, b, base); copy(b, strlen(b)); }
    explicit String(long v, unsigned char base = 10) { clean(); char b[34]; ltoa(v, b, base); copy(b, strlen(b)); }
    explicit String(unsigned long v, unsigned char base = 10) { clean(); char b[33]; ultoa(v, b, base); copy(b, strlen(b)); }
    explicit String(double v, unsigned char places = 2) { clean(); char b[52]; dtostrf(v, 0, places, b); copy(b, strlen(b)); }
    ~String() { free(s); }
    bool reserve(unsigned int size) { return grow(size); }
    unsigned int length() const { return n; }
    const char* c_str() const { return s ? s : ""; }
    String& operator=(const String& t) { if (this == &t) return *this; if (t.s) return copy(t.s, t.n); drop(); return *this; }
    String& operator=(const char* t) { if (t) return copy(t, strlen(t)); drop(); return *this; }
    String& operator=(const __FlashStringHelper* t) { unsigned int k = strlen_P((const char*)t); if (grow(k)) { n = k; strcpy_P(s, (const char*)t); } else drop(); return *this; }
    bool concat(const char* t, unsigned int k) { if (!t) return false; if (k == 0) return true; bool own = s && t >= s && t <= s + n; unsigned int at = own ? t - s : 0; if (!grow(n + k)) return false; memmove(s + n, own ? s + at : t, k); n += k; s[n] = 0; return true; }
    bool concat(const char* t) { return t ? concat(t, strlen(t)) : false; }
    bool concat(const String& t) { return concat(t.c_str(), t.n); }
    bool concat(const __FlashStringHelper* t) { unsigned int k = strlen_P((const char*)t); if (!grow(n + k)) return false; strcpy_P(s + n, (const char*)t); n += k; return true; }
    bool concat(char c) { return concat(&c, 1); }
    bool concat(unsigned char v) { char b[4]; utoa(v, b, 10); return concat(b); }
    bool concat(int v) { char b[8]; itoa(v, b, 10); return concat(b); }
    bool concat(unsigned int v) { char b[7]; utoa(v, b, 10); return concat(b); }
    bool concat(long v) { char b[13]; ltoa(v, b, 10); return concat(b); }
    bool concat(unsigned long v) { char b[12]; ultoa(v, b, 10); return concat(b); }
    bool concat(double v) { char b[46]; dtostrf(v, 4, 2, b); return concat(b); }
    template <class T> String& operator+=(const T& t) { concat(t); return *this; }
    int compareTo(const String& t) const { return strcmp(c_str(), t.c_str()); }
    bool equals(const String& t) const { return n == t.n && compareTo(t) == 0; }
    bool equals(const char* t) const { return strcmp(c_str(), t ? t : "") == 0; }
    bool equalsIgnoreCase(const String& t) const { return n == t.n && strcasecmp(c_str(), t.c_str()) == 0; }
    bool operator==(const String& t) const { return equals(t); }
    bool operator==(const char* t) const { return equals(t); }
    bool operator!=(const String& t) const { return !equals(t); }
    bool operator!=(const char* t) const { return !equals(t); }
    bool operator<(const String& t) const { return compareTo(t) < 0; }
    bool operator>(const String& t) const { return compareTo(t) > 0; }
    bool operator<=(const String& t) const { return compareTo(t) <= 0; }
    bool operator>=(const String& t) const { return compareTo(t) >= 0; }
    operator bool() const { return s != 0; }
    bool startsWith(const String& t, unsigned int at = 0) const { return at + t.n <= n && strncmp(c_str() + at, t.c_str(), t.n) == 0; }
    bool endsWith(const String& t) const { return t.n <= n && strcmp(c_str() + (n - t.n), t.c_str()) == 0; }
    char charAt(unsigned int i) const { return i < n ? s[i] : 0; }
    void setCharAt(unsigned int i, char c) { if (i < n) s[i] = c; }
    char operator[](unsigned int i) const { return charAt(i); }
    char& operator[](unsigned int i) { static char none; if (i >= n) { none = 0; return none; } return s[i]; }
    void getBytes(unsigned char* to, unsigned int size, unsigned int at = 0) const { if (!size) return; unsigned int k = at < n ? n - at : 0; if (k > size - 1) k = size - 1; if (k) memcpy(to, s + at, k); to[k] = 0; }
    void toCharArray(char* to, unsigned int size, unsigned int at = 0) const { getBytes((unsigned char*)to, size, at); }
    char* begin() { return s; }
    char* end() { return s + n; }
    int indexOf(char c, unsigned int at = 0) const { if (at >= n) return -1; const char* p = strchr(s + at, c); return p && c ? p - s : -1; }
    int indexOf(const String& t, unsigned int at = 0) const { if (at >= n) return -1; const char* p = strstr(s + at, t.c_str()); return p ? p - s : -1; }
    int lastIndexOf(char c) const { for (int i = (int)n - 1; i >= 0; i--) if (s[i] == c) return i; return -1; }
    int lastIndexOf(char c, unsigned int at) const { if (at >= n) return -1; for (int i = at; i >= 0; i--) if (s[i] == c) return i; return -1; }
    int lastIndexOf(const String& t) const { return lastIndexOf(t, n - t.n); }
    int lastIndexOf(const String& t, unsigned int at) const { if (t.n == 0 || t.n > n) return -1; if (at > n - t.n) at = n - t.n; for (int i = at; i >= 0; i--) if (strncmp(s + i, t.s, t.n) == 0) return i; return -1; }
    String substring(unsigned int from) const { return substring(from, n); }
    String substring(unsigned int from, unsigned int to) const { if (from > to) { unsigned int x = from; from = to; to = x; } String r; if (from >= n) return r; if (to > n) to = n; r.copy(s + from, to - from); return r; }
    void replace(char a, char b) { for (unsigned int i = 0; i < n; i++) if (s[i] == a) s[i] = b; }
    void replace(const String& a, const String& b) { if (!n || !a.n) return; String r; unsigned int at = 0; for (;;) { const char* p = strstr(s + at, a.c_str()); if (!p) break; r.concat(s + at, p - (s + at)); r.concat(b); at = p - s + a.n; } if (at) { r.concat(s + at, n - at); *this = r; } }
    void remove(unsigned int at) { remove(at, 65535u); }
    void remove(unsigned int at, unsigned int k) { if (at >= n || !k) return; if (k > n - at) k = n - at; memmove(s + at, s + at + k, n - at - k + 1); n -= k; }
    void toLowerCase() { if (s) strlwr(s); }
    void toUpperCase() { if (s) strupr(s); }
    void trim() { if (!n) return; unsigned int a = 0; while (a < n && isspace(s[a])) a++; unsigned int b = n; while (b > a && isspace(s[b - 1])) b--; n = b - a; memmove(s, s + a, n); s[n] = 0; }
    long toInt() const { return s ? atol(s) : 0; }
    float toFloat() const { return s ? atof(s) : 0; }
    double toDouble() const { return toFloat(); }
};
template <class T> String operator+(const String& a, const T& b) { String r(a); r.concat(b); return r; }
inline String operator+(const char* a, const String& b) { String r(a); r.concat(b); return r; }
inline String operator+(const __FlashStringHelper* a, const String& b) { String r(a); r.concat(b); return r; }
inline bool operator==(const char* a, const String& b) { return b.equals(a); }
