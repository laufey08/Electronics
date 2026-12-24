#include "say.h"
#include <util/delay.h>
static uint8_t go(uint8_t c) { TWCR = c | 0x84; while (!(TWCR & 0x80)); return TWSR & 0xF8; }
int main(void) {
    say(); TWBR = 72; _delay_ms(1); uint8_t s[12], n = 0; s[n++] = go(0x20); TWDR = 0x20 << 1; s[n++] = go(0); for (uint8_t i = 0; i < 3; i++) { TWDR = 10 + i; s[n++] = go(0); }
    s[n++] = go(0x20); TWDR = 0x20 << 1 | 1; s[n++] = go(0); uint8_t d[3]; s[n++] = go(0x40); d[0] = TWDR; s[n++] = go(0x40); d[1] = TWDR; s[n++] = go(0); d[2] = TWDR; TWCR = 0x94; while (TWCR & 0x10);
    for (uint8_t i = 0; i < n; i++) printf("%02x ", s[i]); printf("got %d %d %d\n", d[0], d[1], d[2]); uint8_t a = go(0x20); TWDR = 0x33 << 1; uint8_t b = go(0); TWCR = 0x94; while (TWCR & 0x10); printf("nobody %02x %02x\n", a, b); for (;;);
}
