// What the compiler itself needs. Everything here is BENCH's own.
#pragma once
#define NULL 0
typedef signed char int8_t; typedef unsigned char uint8_t; typedef int int16_t; typedef unsigned int uint16_t; typedef long int32_t; typedef unsigned long uint32_t; typedef long long int64_t; typedef unsigned long long uint64_t; typedef unsigned int size_t;
uint8_t __mul8(uint8_t a, uint8_t b); uint16_t __mul16(uint16_t a, uint16_t b); uint32_t __mul32(uint32_t a, uint32_t b);
uint8_t __div8u(uint8_t a, uint8_t b); uint8_t __mod8u(uint8_t a, uint8_t b); uint16_t __div16u(uint16_t a, uint16_t b); uint16_t __mod16u(uint16_t a, uint16_t b); int16_t __div16s(int16_t a, int16_t b); int16_t __mod16s(int16_t a, int16_t b);
uint32_t __div32u(uint32_t a, uint32_t b); uint32_t __mod32u(uint32_t a, uint32_t b); int32_t __div32s(int32_t a, int32_t b); int32_t __mod32s(int32_t a, int32_t b);
float __addsf(float a, float b); float __subsf(float a, float b); float __mulsf(float a, float b); float __divsf(float a, float b); uint8_t __eqsf(float a, float b); uint8_t __ltsf(float a, float b); uint8_t __lesf(float a, float b);
float __float(int32_t x); float __floatu(uint32_t x); int32_t __fix(float x); int32_t __fixu(float x);
void __copy(void* to, const void* from, uint16_t n); void __copyflash(void* to, const void* from, uint16_t n); void __zero(void* to, uint16_t n);
void __delay32(uint32_t cycles); void __delay16(uint16_t rounds);
void __sei(); void __cli(); void __nop(); void __sleep(); void __wdr(); void* __varargs();
uint8_t __lpm1(const void* p); uint16_t __lpm2(const void* p); uint32_t __lpm4(const void* p); float __lpmf(const void* p); uint8_t __elpm1(uint16_t bank, uint16_t p);
void __pixels(volatile uint8_t* port, const uint8_t* data, uint16_t n, uint8_t mask);
const char* __pstr(const char* text);
// Numbers of 64 bits: r, a and b point at them; r may be the same as a or b.
void __add64(void* r, const void* a, const void* b); void __sub64(void* r, const void* a, const void* b); void __and64(void* r, const void* a, const void* b); void __or64(void* r, const void* a, const void* b); void __xor64(void* r, const void* a, const void* b);
inline void __com64(void* r, const void* a) { uint8_t* d = (uint8_t*)r; const uint8_t* s = (const uint8_t*)a; for (uint8_t i = 0; i < 8; i++) d[i] = ~s[i]; }
inline void __neg64(void* r, const void* a) { __com64(r, a); uint8_t* d = (uint8_t*)r; for (uint8_t i = 0; i < 8; i++) if (++d[i]) return; }
inline void __mul64(void* r, const void* a, const void* b) {
    uint8_t t[8]; __zero(t, 8); const uint8_t* x = (const uint8_t*)a; const uint8_t* y = (const uint8_t*)b;
    for (uint8_t i = 0; i < 8; i++) { uint8_t c = 0; for (uint8_t j = 0; i + j < 8; j++) { uint16_t s = (uint16_t)x[i] * y[j] + t[i + j] + c; t[i + j] = s; c = s >> 8; } }
    __copy(r, t, 8);
}
inline void __dm64(uint32_t* q, uint32_t* m, const void* a, const void* b) {
    uint32_t q0 = ((const uint32_t*)a)[0], q1 = ((const uint32_t*)a)[1], d0 = ((const uint32_t*)b)[0], d1 = ((const uint32_t*)b)[1], m0 = 0, m1 = 0;
    for (uint8_t i = 64; i; i--) { uint8_t over = m1 >> 31; m1 = m1 << 1 | m0 >> 31; m0 = m0 << 1 | q1 >> 31; q1 = q1 << 1 | q0 >> 31; q0 <<= 1; if (over || m1 > d1 || (m1 == d1 && m0 >= d0)) { m1 -= d1 + (m0 < d0); m0 -= d0; q0 |= 1; } }
    q[0] = q0; q[1] = q1; m[0] = m0; m[1] = m1;
}
inline void __div64u(void* r, const void* a, const void* b) { uint32_t m[2]; uint32_t q[2]; __dm64(q, m, a, b); __copy(r, q, 8); }
inline void __mod64u(void* r, const void* a, const void* b) { uint32_t m[2]; uint32_t q[2]; __dm64(q, m, a, b); __copy(r, m, 8); }
inline uint8_t __minus64(const void* a) { return ((const uint8_t*)a)[7] & 128; }
inline void __abs64(void* r, const void* a) { if (__minus64(a)) __neg64(r, a); else __copy(r, a, 8); }
inline void __div64s(void* r, const void* a, const void* b) { uint32_t x[2]; uint32_t y[2]; uint8_t s = __minus64(a) ^ __minus64(b); __abs64(x, a); __abs64(y, b); __div64u(r, x, y); if (s) __neg64(r, r); }
inline void __mod64s(void* r, const void* a, const void* b) { uint32_t x[2]; uint32_t y[2]; uint8_t s = __minus64(a); __abs64(x, a); __abs64(y, b); __mod64u(r, x, y); if (s) __neg64(r, r); }
inline void __shl64(void* r, const void* a, uint8_t n) { uint32_t l = ((const uint32_t*)a)[0], h = ((const uint32_t*)a)[1]; if (n >= 32) { h = l; l = 0; n -= 32; } if (n) { h = h << n | l >> (32 - n); l <<= n; } ((uint32_t*)r)[0] = l; ((uint32_t*)r)[1] = h; }
inline void __shr64u(void* r, const void* a, uint8_t n) { uint32_t l = ((const uint32_t*)a)[0], h = ((const uint32_t*)a)[1]; if (n >= 32) { l = h; h = 0; n -= 32; } if (n) { l = l >> n | h << (32 - n); h >>= n; } ((uint32_t*)r)[0] = l; ((uint32_t*)r)[1] = h; }
inline void __shr64s(void* r, const void* a, uint8_t n) { uint32_t l = ((const uint32_t*)a)[0]; int32_t h = ((const int32_t*)a)[1]; if (n >= 32) { l = h; h >>= 31; n -= 32; } if (n) { l = l >> n | (uint32_t)h << (32 - n); h >>= n; } ((uint32_t*)r)[0] = l; ((uint32_t*)r)[1] = h; }
inline int8_t __cmp64u(const void* a, const void* b) { const uint32_t* x = (const uint32_t*)a; const uint32_t* y = (const uint32_t*)b; if (x[1] != y[1]) return x[1] < y[1] ? -1 : 1; return x[0] == y[0] ? 0 : x[0] < y[0] ? -1 : 1; }
inline int8_t __cmp64s(const void* a, const void* b) { int32_t x = ((const int32_t*)a)[1], y = ((const int32_t*)b)[1]; if (x != y) return x < y ? -1 : 1; return __cmp64u(a, b); }
inline float __floatull(const void* a) { uint32_t l = ((const uint32_t*)a)[0], h = ((const uint32_t*)a)[1]; uint8_t e = 0; while (h) { l = l >> 1 | h << 31 | (l & 1); h >>= 1; e++; } float f = __floatu(l); if (l) *(uint32_t*)&f += (uint32_t)e << 23; return f; }
inline float __floatll(const void* a) { uint32_t x[2]; __abs64(x, a); float f = __floatull(x); return __minus64(a) ? -f : f; }
inline void __fixull(void* r, float f) { uint32_t b = *(uint32_t*)&f; int16_t e = (int16_t)(b >> 23 & 255) - 150; uint32_t* d = (uint32_t*)r; d[1] = 0; d[0] = (b & 0x7FFFFFUL) | 0x800000UL; if (e < -23) d[0] = 0; else if (e < 0) d[0] >>= -e; else __shl64(r, r, e > 63 ? 63 : e); if (b >> 31) __neg64(r, r); }
inline void __fixll(void* r, float f) { __fixull(r, f); }
