#include "say.h"
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
static uint32_t seed = 12345; static uint32_t rnd(void) { return seed = seed * 1103515245UL + 12345; }
static uint16_t crc(const uint8_t* p, int n) { uint16_t c = 0xFFFF; while (n--) { c ^= (uint16_t)*p++ << 8; for (uint8_t i = 0; i < 8; i++) c = c & 0x8000 ? c << 1 ^ 0x1021 : c << 1; } return c; }
static int cmp(const void* a, const void* b) { int16_t x = *(const int16_t*)a, y = *(const int16_t*)b; return x < y ? -1 : x > y; }
static uint32_t fib(uint8_t n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); }
int main(void) {
    say(); int16_t a[64]; for (uint8_t i = 0; i < 64; i++) a[i] = rnd() >> 8; qsort(a, 64, 2, cmp); for (uint8_t i = 0; i < 64; i += 9) printf("%d ", a[i]); printf("\ncrc %04x fib %lu\n", crc((uint8_t*)a, 128), fib(15));
    for (uint8_t i = 0; i < 12; i++) { int32_t x = rnd(), y = (int32_t)rnd() >> 12; uint32_t u = rnd(), v = rnd() >> 20; printf("%ld %ld %ld %lu %lu\n", x / y, x % y, x * y, u / (v + 1), u % (v + 1)); }
    float s = 0; for (uint8_t i = 1; i < 40; i++) s += sin(i * 0.1) / i + sqrt(i) - exp(-i * 0.2) * log(i); printf("%ld\n", (long)(s * 1000)); uint64_t q = 1; for (uint8_t i = 1; i < 20; i++) q *= i; printf("%08lx%08lx\n", (uint32_t)(q >> 32), (uint32_t)q);
    char b[40]; strcpy(b, "bench"); strcat(b, " chip"); printf("%s %d %d\n", b, (int)strlen(b), strcmp(b, "bench") > 0); printf("end\n"); for (;;);
}
