#pragma once
#include <builtin.h>
#include <stdarg.h>
#include <stdlib.h>
#define EOF (-1)
#define __SRD 1
#define __SWR 2
#define _FDEV_SETUP_READ __SRD
#define _FDEV_SETUP_WRITE __SWR
#define _FDEV_SETUP_RW 3
#define _FDEV_ERR (-1)
#define _FDEV_EOF (-2)
struct __file { int (*put)(char, __file*); int (*get)(__file*); uint8_t flags; void* udata; int back; };
typedef struct __file FILE;
#define FDEV_SETUP_STREAM(p, g, f) { p, g, f, 0, -1 }
#define fdev_setup_stream(s, p, g, f) do { (s)->put = p; (s)->get = g; (s)->flags = f; (s)->udata = 0; (s)->back = -1; } while (0)
#define fdev_set_udata(s, u) ((s)->udata = (u))
#define fdev_get_udata(s) ((s)->udata)
FILE* stdin = 0; FILE* stdout = 0; FILE* stderr = 0;
// Where the characters go: into a text, or to a stream.
struct __Out { char* to; size_t room; FILE* file; int count; bool flash;
    void put(char c) { count++; if (file) { if (file->put) file->put(c, file); } else if (room > 1) { *to++ = c; room--; } }
    void pad(char c, int n) { while (n-- > 0) put(c); } };
inline char __get(const char* p, bool flash) { return flash ? (char)__lpm1(p) : *p; }
// As on the real chip, %f prints a ? unless the program asks for more: dtostrf() or Serial.print() write decimals.
inline int __format(__Out* o, const char* f, va_list a) {
    for (;;) {
        char c = __get(f++, o->flash); if (!c) break; if (c != '%') { o->put(c); continue; } bool left = false, zero = false, plus = false, space = false, alt = false; int width = 0, prec = -1; uint8_t size = 0;
        for (;; f++) { c = __get(f, o->flash); if (c == '-') left = true; else if (c == '0') zero = true; else if (c == '+') plus = true; else if (c == ' ') space = true; else if (c == '#') alt = true; else break; }
        if (c == '*') { width = va_arg(a, int); if (width < 0) { left = true; width = -width; } f++; } else while (isdigit(c)) { width = width * 10 + (c - '0'); c = __get(++f, o->flash); } c = __get(f, o->flash);
        if (c == '.') { prec = 0; c = __get(++f, o->flash); if (c == '*') { prec = va_arg(a, int); c = __get(++f, o->flash); } else while (isdigit(c)) { prec = prec * 10 + (c - '0'); c = __get(++f, o->flash); } }
        while (c == 'l' || c == 'h' || c == 'z' || c == 't' || c == 'j') { if (c == 'l') size++; c = __get(++f, o->flash); } f++; if (!c) break;
        if (c == '%') { o->put('%'); continue; } if (c == 'c') { char x = va_arg(a, int); if (!left) o->pad(' ', width - 1); o->put(x); if (left) o->pad(' ', width - 1); continue; }
        if (c == 's' || c == 'S') { const char* s = va_arg(a, const char*); bool fl = c == 'S'; if (!s) { s = "(null)"; fl = false; } int n = 0; while ((prec < 0 || n < prec) && __get(s + n, fl)) n++; if (!left) o->pad(' ', width - n); for (int i = 0; i < n; i++) o->put(__get(s + i, fl)); if (left) o->pad(' ', width - n); continue; }
        if (c == 'f' || c == 'F' || c == 'e' || c == 'E' || c == 'g' || c == 'G') { va_arg(a, double); if (!left) o->pad(' ', width - 1); o->put('?'); if (left) o->pad(' ', width - 1); continue; }
        char b[36]; uint8_t base = 10; bool neg = false; unsigned long v; char sign = 0;
        if (c == 'd' || c == 'i') { long x = size > 1 ? (long)va_arg(a, long long) : size ? va_arg(a, long) : va_arg(a, int); neg = x < 0; v = neg ? -x : x; sign = neg ? '-' : plus ? '+' : space ? ' ' : 0; }
        else { v = size > 1 ? (unsigned long)va_arg(a, long long) : size ? va_arg(a, unsigned long) : va_arg(a, unsigned int); if (c == 'x' || c == 'X') base = 16; else if (c == 'p') { base = 16; alt = true; } else if (c == 'o') base = 8; else if (c != 'u') { o->put(c); continue; } }
        uint8_t n = 0; bool none = v == 0; while (v) { uint8_t d = v % base; v /= base; b[n++] = d < 10 ? '0' + d : (c == 'X' ? 'A' : 'a') - 10 + d; } if (none && prec != 0) b[n++] = '0';
        uint8_t pre = sign ? 1 : 0; if (alt && base == 16 && !none) pre = 2; if (alt && base == 8 && !none && prec <= n) prec = n + 1; int zeros = prec > n ? prec - n : 0; if (zero && !left && prec < 0 && width > n + pre) zeros = width - n - pre; int fill = width - n - pre - zeros;
        if (!left) o->pad(' ', fill); if (sign) o->put(sign); else if (pre == 2) { o->put('0'); o->put(c == 'X' ? 'X' : 'x'); } o->pad('0', zeros); while (n) o->put(b[--n]); if (left) o->pad(' ', fill);
    }
    return o->count;
}
inline int vsnprintf(char* s, size_t n, const char* f, va_list a) { __Out o = {s, n, 0, 0, false}; __format(&o, f, a); if (n) *o.to = 0; return o.count; }
inline int vsprintf(char* s, const char* f, va_list a) { return vsnprintf(s, 0x7FFF, f, a); }
inline int snprintf(char* s, size_t n, const char* f, ...) { va_list a; va_start(a, f); return vsnprintf(s, n, f, a); }
inline int sprintf(char* s, const char* f, ...) { va_list a; va_start(a, f); return vsnprintf(s, 0x7FFF, f, a); }
inline int snprintf_P(char* s, size_t n, const char* f, ...) { va_list a; va_start(a, f); __Out o = {s, n, 0, 0, true}; __format(&o, f, a); if (n) *o.to = 0; return o.count; }
inline int sprintf_P(char* s, const char* f, ...) { va_list a; va_start(a, f); __Out o = {s, 0x7FFF, 0, 0, true}; __format(&o, f, a); *o.to = 0; return o.count; }
inline int vfprintf(FILE* s, const char* f, va_list a) { __Out o = {0, 0, s, 0, false}; if (!s) return -1; return __format(&o, f, a); }
inline int fprintf(FILE* s, const char* f, ...) { va_list a; va_start(a, f); return vfprintf(s, f, a); }
inline int printf(const char* f, ...) { va_list a; va_start(a, f); return vfprintf(stdout, f, a); }
inline int printf_P(const char* f, ...) { va_list a; va_start(a, f); if (!stdout) return -1; __Out o = {0, 0, stdout, 0, true}; return __format(&o, f, a); }
inline int fputc(int c, FILE* s) { return s && s->put && s->put(c, s) == 0 ? c : EOF; }
inline int fgetc(FILE* s) { if (!s || !s->get) return EOF; if (s->back >= 0) { int c = s->back; s->back = -1; return c; } int c = s->get(s); return c < 0 ? EOF : c & 255; }
inline int ungetc(int c, FILE* s) { s->back = c & 255; return c; }
inline int fputs(const char* t, FILE* s) { while (*t) fputc(*t++, s); return 0; }
inline char* fgets(char* t, int n, FILE* s) { char* p = t; while (--n > 0) { int c = fgetc(s); if (c < 0) { if (p == t) return NULL; break; } *p++ = c; if (c == '\n') break; } *p = 0; return t; }
inline int puts(const char* t) { fputs(t, stdout); return fputc('\n', stdout); }
#define putc fputc
#define getc fgetc
inline int putchar(int c) { return fputc(c, stdout); }
inline int getchar() { return fgetc(stdin); }
// Reads numbers and words out of a text.
inline int vsscanf(const char* s, const char* f, va_list a) {
    int done = 0; const char* start = s; for (; *f; f++) { if (isspace(*f)) { while (isspace(*s)) s++; continue; } if (*f != '%') { if (*s != *f) return done; s++; continue; }
        f++; if (*f == '%') { if (*s++ != '%') return done; continue; } bool skip = *f == '*'; if (skip) f++; int width = 0; while (isdigit(*f)) width = width * 10 + (*f++ - '0'); if (!width) width = 0x7FFF; int8_t size = 0; for (;; f++) { if (*f == 'l') size++; else if (*f == 'h') size--; else break; } char c = *f;
        if (c == 'n') { *va_arg(a, int*) = s - start; continue; } if (c != 'c' && c != '[') while (isspace(*s)) s++; if (!*s) return done ? done : -1;
        if (c == 'c') { char* t = skip ? 0 : va_arg(a, char*); if (width == 0x7FFF) width = 1; while (width-- && *s) { if (t) *t++ = *s; s++; } }
        else if (c == 's') { char* t = skip ? 0 : va_arg(a, char*); while (width-- && *s && !isspace(*s)) { if (t) *t++ = *s; s++; } if (t) *t = 0; }
        else if (c == '[') { char* t = skip ? 0 : va_arg(a, char*); f++; bool no = *f == '^'; if (no) f++; const char* set = f; do f++; while (*f && *f != ']'); int n = 0; while (width-- && *s) { bool in = false; for (const char* q = set; q < f; q++) if (q + 2 < f && q[1] == '-') { if (*s >= *q && *s <= q[2]) in = true; q += 2; } else if (*q == *s) in = true; if (in == no) break; if (t) *t++ = *s; s++; n++; } if (!n) return done; if (t) *t = 0; }
        else { char b[24]; uint8_t n = 0; while (n < 23 && n < width && s[n] && !isspace(s[n])) { b[n] = s[n]; n++; } b[n] = 0; char* e; if (c == 'f' || c == 'e' || c == 'g') { float x = strtod(b, &e); if (e == b) return done; if (!skip) *va_arg(a, float*) = x; } else { long x = c == 'u' ? (long)strtoul(b, &e, 10) : strtol(b, &e, c == 'x' || c == 'X' ? 16 : c == 'o' ? 8 : c == 'i' ? 0 : 10); if (e == b) return done; if (!skip) { void* p = va_arg(a, void*); if (size > 0) *(long*)p = x; else if (size < -1) *(char*)p = x; else *(int*)p = x; } } s += e - b; }
        if (!skip) done++; }
    return done;
}
inline int sscanf(const char* s, const char* f, ...) { va_list a; va_start(a, f); return vsscanf(s, f, a); }
