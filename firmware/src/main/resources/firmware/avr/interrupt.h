#pragma once
#include <avr/io.h>
#define sei() __sei()
#define cli() __cli()
#define ISR_BLOCK
#define ISR_NOBLOCK __attribute__((interrupt))
#define ISR_NAKED __attribute__((naked))
#define ISR(vector, ...) void vector(void) __attribute__((signal)) __VA_ARGS__; void vector(void)
#define SIGNAL(vector) ISR(vector)
#define EMPTY_INTERRUPT(vector) ISR(vector) { }
#define reti() asm("reti")
