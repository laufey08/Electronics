// Waiting by counting clock cycles.
#pragma once
#include <builtin.h>
#define _delay_ms(t) __delay32((uint32_t)((t) * (F_CPU / 1000.0)))
#define _delay_us(t) __delay32((uint32_t)((t) * (F_CPU / 1000000.0) + 0.999))
#define __builtin_avr_delay_cycles(n) __delay32(n)
#define _delay_loop_1(n) __delay16(((n) * 3 + 3) / 4)
#define _delay_loop_2(n) __delay16(n)
