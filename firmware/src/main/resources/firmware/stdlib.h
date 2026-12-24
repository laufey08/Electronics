#pragma once
#include <builtin.h>
#include <ctype.h>
#include <string.h>
#define RAND_MAX 0x7FFF
#define RANDOM_MAX 0x7FFFFFFFL
#define EXIT_SUCCESS 0
#define EXIT_FAILURE 1
extern char __heap_start; extern char __ram_end;
struct __hole { size_t size; __hole* next; };
char* __brkval = 0; size_t __malloc_margin = 128; __hole* __holes = 0;
// Free pieces are kept in the order of their addresses, so that neighbours can grow together again.
void* malloc(size_t n) {
    if (n < 2) n = 2; __hole* best = NULL; __hole* before = NULL; __hole* last = NULL;
    for (__hole* h = __holes; h; last = h, h = h->next) if (h->size >= n && (!best || h->size < best->size)) { best = h; before = last; }
    if (best) {
        if (best->size >= n + 4) { best->size -= n + 2; char* p = (char*)&best->next + best->size; *(size_t*)p = n; return p + 2; }
        if (before) before->next = best->next; else __holes = best->next; return &best->next;
    }
    if (!__brkval) __brkval = &__heap_start; char* p = __brkval; if (n > 60000 || p + n + 2 > (char*)SP - __malloc_margin) return NULL; __brkval = p + n + 2; *(size_t*)p = n; return p + 2;
}
void free(void* p) {
    if (!p) return; __hole* x = (__hole*)((char*)p - 2); __hole* a = NULL; __hole* b = __holes; while (b && b < x) { a = b; b = b->next; } x->next = b; if (a) a->next = x; else __holes = x;
    if (b && (char*)&x->next + x->size == (char*)b) { x->size += b->size + 2; x->next = b->next; }
    if (a && (char*)&a->next + a->size == (char*)x) { a->size += x->size + 2; a->next = x->next; x = a; }
    if ((char*)&x->next + x->size == __brkval) { __brkval = (char*)x; if (__holes == x) __holes = NULL; else { a = __holes; while (a->next != x) a = a->next; a->next = NULL; } }
}
inline void* calloc(size_t a, size_t b) { void* p = malloc(a * b); if (p) memset(p, 0, a * b); return p; }
inline void* realloc(void* p, size_t n) { if (!p) return malloc(n); size_t old = ((size_t*)p)[-1]; if (n <= old) return p; void* q = malloc(n); if (q) { memcpy(q, p, old); free(p); } return q; }
inline void exit(int code) { __cli(); for (;;) { } }
inline void abort() { exit(1); }
inline int abs(int x) { return x < 0 ? -x : x; }
inline long labs(long x) { return x < 0 ? -x : x; }
typedef struct { int quot; int rem; } div_t; typedef struct { long quot; long rem; } ldiv_t;
inline div_t div(int a, int b) { div_t r; r.quot = a / b; r.rem = a % b; return r; }
inline ldiv_t ldiv(long a, long b) { ldiv_t r; r.quot = a / b; r.rem = a % b; return r; }
// The random numbers of Park and Miller, "Random number generators: good ones are hard to find", 1988.
unsigned long __rand = 1; unsigned long __random = 1;
inline long __next(unsigned long* at) { long x = *at; if (!x) x = 123459876L; long h = x / 127773L; x = 16807L * (x - h * 127773L) - 2836L * h; if (x < 0) x += 0x7FFFFFFFL; *at = x; return x; }
inline int rand() { return __next(&__rand) & RAND_MAX; }
inline void srand(unsigned int s) { __rand = s; }
inline int rand_r(unsigned long* at) { return __next(at) & RAND_MAX; }
inline long random() { return __next(&__random) & RANDOM_MAX; }
inline void srandom(unsigned long s) { __random = s; }
inline char* ultoa(unsigned long v, char* s, int base) { char* p = s; if (base < 2 || base > 36) { *s = 0; return s; } do { uint8_t d = v % base; v /= base; *p++ = d < 10 ? '0' + d : 'a' - 10 + d; } while (v); *p = 0; return strrev(s); }
inline char* ltoa(long v, char* s, int base) { if (v < 0 && base == 10) { *s = '-'; ultoa(-v, s + 1, base); return s; } return ultoa(v, s, base); }
inline char* utoa(unsigned int v, char* s, int base) { return ultoa(v, s, base); }
inline char* itoa(int v, char* s, int base) { return base == 10 ? ltoa(v, s, base) : ultoa((unsigned int)v, s, base); }
inline unsigned long strtoul(const char* s, char** end, int base) {
    const char* p = s; while (isspace(*p)) p++; bool neg = *p == '-'; if (*p == '-' || *p == '+') p++; if ((base == 0 || base == 16) && *p == '0' && (p[1] | 32) == 'x' && isxdigit(p[2])) { p += 2; base = 16; } else if (base == 0) base = *p == '0' ? 8 : 10;
    unsigned long v = 0; bool any = false, over = false; for (;; p++) { char c = *p; uint8_t d; if (isdigit(c)) d = c - '0'; else if (isalpha(c)) d = (c | 32) - 'a' + 10; else break; if (d >= base) break; if (v > (0xFFFFFFFFUL - d) / base) over = true; v = v * base + d; any = true; }
    if (end) *end = (char*)(any ? p : s); return over ? 0xFFFFFFFFUL : neg ? -v : v;
}
inline long strtol(const char* s, char** end, int base) { const char* p = s; while (isspace(*p)) p++; bool neg = *p == '-'; if (neg || *p == '+') p++; if (isspace(*p) || *p == '-' || *p == '+') { if (end) *end = (char*)s; return 0; } char* e; unsigned long v = strtoul(p, &e, base); if (end) *end = e == p ? (char*)s : e; if (v > 0x7FFFFFFFUL + neg) return neg ? -0x7FFFFFFFL - 1 : 0x7FFFFFFFL; return neg ? -(long)v : (long)v; }
inline long atol(const char* s) { while (isspace(*s)) s++; bool neg = *s == '-'; if (neg || *s == '+') s++; long v = 0; while (isdigit(*s)) v = v * 10 + (*s++ - '0'); return neg ? -v : v; }
inline int atoi(const char* s) { return (int)atol(s); }
inline double strtod(const char* s, char** end) {
    const char* p = s; while (isspace(*p)) p++; bool neg = *p == '-'; if (neg || *p == '+') p++; unsigned long m = 0; int e = 0; bool any = false;
    for (;; p++) { if (isdigit(*p)) { any = true; if (m < 100000000UL) m = m * 10 + (*p - '0'); else e++; } else break; }
    if (*p == '.') { p++; for (; isdigit(*p); p++) { any = true; if (m < 100000000UL) { m = m * 10 + (*p - '0'); e--; } } }
    if (!any) { if (end) *end = (char*)s; return 0; } if ((*p | 32) == 'e') { const char* q = p + 1; bool n = *q == '-'; if (n || *q == '+') q++; if (isdigit(*q)) { int x = 0; while (isdigit(*q)) { if (x < 1000) x = x * 10 + (*q - '0'); q++; } e += n ? -x : x; p = q; } }
    if (end) *end = (char*)p; float f = m; bool down = e < 0; if (down) e = -e; float t = 10, k = 1; if (e > 60) e = 60; for (; e; e >>= 1, t *= t) if (e & 1) { if (down && k > 1e30f / t) { f /= k; k = 1; } k *= t; } f = down ? f / k : f * k; return neg ? -f : f;
}
inline double atof(const char* s) { return strtod(s, 0); }
inline void* bsearch(const void* key, const void* base, size_t n, size_t size, int (*cmp)(const void*, const void*)) { const char* a = (const char*)base; while (n) { const char* m = a + (n / 2) * size; int c = cmp(key, m); if (!c) return (void*)m; if (c > 0) { a = m + size; n -= n / 2 + 1; } else n /= 2; } return NULL; }
inline void __swap(char* a, char* b, size_t n) { while (n--) { char c = *a; *a++ = *b; *b++ = c; } }
// Sorted in place as a heap: no worst case and no memory.
inline void qsort(void* base, size_t n, size_t size, int (*cmp)(const void*, const void*)) {
    if (n < 2) return; char* a = (char*)base; size_t start = n / 2, end = n;
    while (end > 1) { if (start) start--; else { end--; __swap(a, a + end * size, size); if (end == 1) return; } size_t r = start; for (;;) { size_t c = 2 * r + 1; if (c >= end) break; if (c + 1 < end && cmp(a + c * size, a + (c + 1) * size) < 0) c++; if (cmp(a + r * size, a + c * size) >= 0) break; __swap(a + r * size, a + c * size, size); r = c; } }
}
// The exact decimal digits of a positive number, given by its bits: whole ones first (at least one), then [digits] more, rounded. Seven digits count, the rest are 0.
inline uint8_t __digits(uint32_t u, uint8_t* d, uint8_t digits) {
    float f = *(float*)&u; int8_t e = 0; for (uint8_t i = 0; i < 42; i++) d[i] = 0; if (f == 0) return 1;
    static const float up[] __attribute__((progmem)) = {1e32f, 1e16f, 1e8f, 1e4f, 1e2f, 1e1f};
    if (f >= 10) { uint8_t b = 32; for (uint8_t i = 0; i < 6; i++, b >>= 1) { float t = __lpmf(up + i); if (f >= t) { f /= t; e += b; } } } else if (f < 1) { uint8_t b = 32; for (uint8_t i = 0; i < 6; i++, b >>= 1) { float t = __lpmf(up + i); if (f * t < 10) { f *= t; e -= b; } } if (f < 1) { f *= 10; e--; } }
    int keep = e + 1 + digits; if (keep > 8) keep = 8; if (keep < 0) return 1; uint32_t m = (uint32_t)(f * 1e7f + 0.5f); uint32_t half = 50000000UL; for (int8_t i = 0; i < keep; i++) half /= 10; m += half; if (m >= 100000000UL) { m /= 10; e++; keep++; if (keep > 8) keep = 8; }
    uint8_t t[8]; for (int8_t i = 7; i >= 0; i--) { t[i] = m % 10; m /= 10; } uint8_t whole = e < 0 ? 1 : e + 1; int8_t at = e < 0 ? -e : 0; for (int8_t i = 0; i < keep; i++) if (at + i < 42) d[at + i] = t[i]; return whole;
}
// A decimal number with a fixed number of digits, as dtostrf(value, width, digits, text) promises.
inline char* dtostrf(double v, signed char width, unsigned char digits, char* s) {
    char b[50]; uint8_t n = 0; union { float f; uint32_t u; } k; k.f = v; bool neg = k.u >> 31; k.u &= 0x7FFFFFFFUL; if (k.u > 0x7F800000UL) { strcpy(b, "NAN"); neg = false; n = 3; } else if (k.u == 0x7F800000UL) { strcpy(b, "INF"); n = 3; }
    else { uint8_t d[42]; if (digits > 40) digits = 40; uint8_t whole = __digits(k.u, d, digits); for (uint8_t i = 0; i < whole; i++) b[n++] = '0' + d[i]; if (digits) { b[n++] = '.'; for (uint8_t i = 0; i < digits && n < 48; i++) b[n++] = whole + i < 42 ? '0' + d[whole + i] : '0'; } }
    char* p = s; int w = width < 0 ? -width : width; uint8_t len = n + neg; if (width > 0) while (w-- > len) *p++ = ' '; if (neg) *p++ = '-'; for (uint8_t i = 0; i < n; i++) *p++ = b[i]; if (width < 0) while (w-- > len) *p++ = ' '; *p = 0; return s;
}
