// Serial output without any library, so that both compilers can be compared on the language alone.
#pragma once
#include <avr/io.h>
#include <stdint.h>
#ifdef UBRRL
#define UBRR0L UBRRL
#define UCSR0A UCSRA
#define UCSR0B UCSRB
#define UDR0 UDR
#define UDRE0 UDRE
#define TXEN0 TXEN
#define RXEN0 RXEN
#define U2X0 U2X
#endif
#ifdef __AVR_ATtiny85__
// No serial port: the byte waits in a register and a pin turns over.
static void begin() { DDRB |= 16; }
static void out(char c) { GPIOR0 = c; PORTB ^= 16; }
#else
static void begin() { UCSR0A = 1 << U2X0; UBRR0L = 0; UCSR0B = 1 << TXEN0 | 1 << RXEN0; }
static void out(char c) { while (!(UCSR0A & (1 << UDRE0))); UDR0 = c; }
#endif
static void text(const char* s) { while (*s) out(*s++); }
static void hexn(uint32_t x, uint8_t n) { while (n--) { uint8_t d = (x >> (n * 4)) & 15; out(d < 10 ? '0' + d : 'a' + d - 10); } }
static void h1(uint8_t x) { hexn(x, 2); out(' '); }
static void h2(uint16_t x) { hexn(x, 4); out(' '); }
static void h4(uint32_t x) { hexn(x, 8); out(' '); }
static void h8(uint64_t x) { hexn((uint32_t)(x >> 32), 8); hexn((uint32_t)x, 8); out(' '); }
static void hf(float x) { union { float f; uint32_t u; } k; k.f = x; if ((k.u & 0x7F800000UL) == 0x7F800000UL && (k.u & 0x7FFFFFUL)) text("nan "); else h4(k.u & 0x7F800000UL ? k.u : k.u & 0x80000000UL); }  // our sums have no numbers below 1.2e-38
static void nl() { out('\n'); }
static uint32_t seed = 1; static uint32_t rnd() { seed ^= seed << 13; seed ^= seed >> 17; seed ^= seed << 5; return seed; }
