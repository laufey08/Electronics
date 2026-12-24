#include "say.h"
static volatile uint8_t box[3], n, seen[16], k;
ISR(TWI_vect) { uint8_t s = TWSR & 0xF8; if (k < 16) seen[k++] = s; if (s == 0x60) n = 0; else if (s == 0x80) box[n++] = TWDR; else if (s == 0xA8 || s == 0xB8) { if (s == 0xA8) n = 0; TWDR = box[n++] * 2; } TWCR = 0xC5; }
int main(void) { say(); TWAR = 0x20 << 1; TWCR = 0x45; sei(); while (!(UCSR0A & 0x80)); for (uint8_t i = 0; i < k; i++) printf("%02x ", seen[i]); printf("\n"); for (;;); }
