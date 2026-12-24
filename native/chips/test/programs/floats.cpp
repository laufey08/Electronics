// Floating point: sums, products, quotients, comparisons and conversions, with every kind of special number.
#include "speak.h"
static float mk(uint32_t u) { union { float f; uint32_t u; } k; k.u = u; return k.f; }
static const uint32_t some[] = {0, 0x80000000, 0x3F800000, 0xBF800000, 0x7F800000, 0xFF800000, 0x7FC00000, 0x40490FDB, 0x33800000, 0x34000000, 0x4B7FFFFF, 0x4B800000, 0x7F7FFFFF, 0x01000000, 0x3F7FFFFF, 0x3DCCCCCD};
static void pair(float a, float b) { volatile float x = a, y = b; a = x; b = y; hf(a + b); hf(a - b); hf(a * b); hf(a / b); out('0' + (a < b)); out('0' + (a <= b)); out('0' + (a > b)); out('0' + (a >= b)); out('0' + (a == b)); out('0' + (a != b)); nl(); }
int main() { begin(); for (uint8_t i = 0; i < 16; i++) for (uint8_t j = 0; j < 16; j++) pair(mk(some[i]), mk(some[j]));
    for (uint16_t i = 0; i < 1500; i++) { uint32_t u = rnd(), v = rnd(); u = (u & 0x807FFFFF) | ((uint32_t)(rnd() % 40 + 107) << 23); v = (v & 0x807FFFFF) | ((uint32_t)(rnd() % 40 + 107) << 23); if (i & 1) v = u ^ (v & 0x80000007); if (i % 5 == 0) u &= 0xFFF00000; pair(mk(u), mk(v)); }
    for (uint16_t i = 0; i < 500; i++) { volatile int32_t v = rnd() >> (rnd() & 31); int32_t x = v; float f = x; hf(f); hf(-f); hf((float)(uint32_t)(x * 5)); hf((int8_t)x); hf((uint8_t)x); hf((int16_t)x); hf((uint16_t)x); f = f / 1024; h4((int32_t)f); h2((int16_t)(f / 4096)); h1((uint8_t)(f / 1e7f)); h4((uint32_t)(f < 0 ? -f : f)); hf(f + 1); hf(2.5 * f); out('0' + (f ? 1 : 0)); int64_t q = (int64_t)x * x * (x & 0xFF); hf(q); hf((uint64_t)q); h8((int64_t)(f * 1e6f)); f += 3; f *= 0.1; f -= 1; f++; --f; hf(f); int16_t k = 100; k *= 0.7; k += f / 1e6; h2(k); nl(); }
    text("end\n"); for (;;); }
