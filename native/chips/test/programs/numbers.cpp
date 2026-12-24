// Every operator on every size of number.
#include "speak.h"
template <class T> static void ints(void (*show)(T), uint8_t rounds) {
    for (uint8_t i = 0; i < rounds; i++) {
        volatile T va = (T)rnd(), vb = (T)(rnd() >> (rnd() & 31)); if (sizeof(T) == 8) { va = va << 31 ^ (T)rnd(); vb = vb << 16 ^ (T)(rnd() & 0xFFFF); } T a = va, b = vb; if (!b) b = 3; uint8_t n = rnd() & (sizeof(T) * 8 - 1);
        show(a + b); show(a - b); show(a * b); show(a / b); show(a % b); show(a & b); show(a | b); show(a ^ b); show(~a); show(-a); show(a << n); show(a >> n); show(a << 1); show(a >> 1); show(a >> (sizeof(T) * 8 - 1)); show(a << (sizeof(T) * 4)); show(a >> (sizeof(T) * 4 + 2));
        show(a / 10); show(a % 10); show(a / 16); show(a % 8); show(a * 5); show(a * 100); show(a + 1); show(a - 1); show(a + 100); show(a & 0x0F); show(a | 0x40); show(a ^ 1);
        out('0' + (a < b)); out('0' + (a <= b)); out('0' + (a > b)); out('0' + (a >= b)); out('0' + (a == b)); out('0' + (a != b)); out('0' + (a < 0)); out('0' + (a > 5)); out('0' + (a <= 5)); out('0' + !a); out('0' + (a && b)); out('0' + (a & 4 ? 1 : 0)); out('0' + (a == a)); out(' ');
        T c = a; c += b; show(c); c -= a; show(c); c *= b; show(c); c = a; c /= b; show(c); c = a; c %= b; show(c); c <<= 3; show(c); c >>= 2; show(c); c ^= a; show(c); c |= b; show(c); c &= a; show(c); show(c++); show(++c); show(c--); show(--c); nl();
    }
}
static void s1(int8_t x) { h1(x); } static void s2(int16_t x) { h2(x); } static void s4(int32_t x) { h4(x); } static void s8(int64_t x) { h8(x); }
static void casts(uint8_t rounds) { for (uint8_t i = 0; i < rounds; i++) { volatile int32_t v = rnd(); int32_t x = v; h2((int8_t)x); h2((uint8_t)x); h4((int8_t)x); h4((uint8_t)x); h4((int16_t)x); h4((uint16_t)x); h8(x); h8((uint32_t)x); h8((int8_t)x); int64_t y = (int64_t)x * 1234567; h8(y); h4(y); h2(y); h1(y); out('0' + (bool)(x & 0xFF00)); bool b = x & 0x100; out('0' + b); nl(); } }
static void mixed(uint8_t rounds) { for (uint8_t i = 0; i < rounds; i++) { volatile uint8_t vu = rnd(); volatile int8_t vs = rnd(); volatile uint16_t vw = rnd(); volatile int32_t vl = rnd(); uint8_t u = vu; int8_t s = vs; uint16_t w = vw; int32_t l = vl;
    h2(u + s); h2(u * s); h2(s * s); h2(u * u); h2(u - 300); h4(l + s); h4(l * u); h4(w * 3L); h4((uint32_t)w * w); h2(u << 4); h2((u << 8) | (uint8_t)s); h2(s >> 2); h1((u + s) / 2); h1(u / 3 + s / 3); h1(u % 7); h2(w / 100); h2(w % 100 + u); h1((u * 3 + 128) >> 8); h1(~u >> 1); h4(l >> 8); h4(u ? l : s); out('0' + (s < u)); out('0' + (w > 1000 && u < 200)); out('0' + (u == (uint8_t)s)); out('0' + (s == -5)); out('0' + (-s > 20)); out('0' + (u - 10 < 0)); out('0' + ((uint8_t)(u - 10) < 100)); out('0' + (u + 200 > 255)); nl(); } }
int main() { begin(); ints<int8_t>(s1, 30); ints<uint8_t>(h1, 30); ints<int16_t>(s2, 30); ints<uint16_t>(h2, 30); ints<int32_t>(s4, 30); ints<uint32_t>(h4, 30); ints<int64_t>(s8, 20); ints<uint64_t>(h8, 20); casts(20); mixed(60); text("end\n"); for (;;); }
