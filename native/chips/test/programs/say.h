// A tiny serial output for the test programs, for every chip that has a serial port.
#pragma once
#include <avr/interrupt.h>
#include <avr/io.h>
#include <stdio.h>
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
static int sayc(char c, FILE* f) { while (!(UCSR0A & (1 << UDRE0))); UDR0 = c; return 0; }
static FILE sayout = FDEV_SETUP_STREAM(sayc, NULL, _FDEV_SETUP_WRITE);
static void say(void) { UCSR0A = 1 << U2X0; UBRR0L = 1; UCSR0B = 1 << TXEN0 | 1 << RXEN0; stdout = &sayout; }
