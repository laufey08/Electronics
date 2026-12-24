// Switching parts of the chip off. BENCH's supply current does not follow these bits.
#pragma once
#include <avr/interrupt.h>
#ifdef PRR
#define __POWERREG PRR
#endif
#ifdef PRR0
#define __POWERREG PRR0
#endif
#ifdef __POWERREG
#define power_adc_enable() (__POWERREG &= (uint8_t)~(1 << PRADC))
#define power_adc_disable() (__POWERREG |= 1 << PRADC)
#define power_all_enable() (__POWERREG = 0)
#define power_all_disable() (__POWERREG = 255)
#endif
#ifdef CLKPR
typedef enum { clock_div_1 = 0, clock_div_2, clock_div_4, clock_div_8, clock_div_16, clock_div_32, clock_div_64, clock_div_128, clock_div_256 } clock_div_t;
inline void clock_prescale_set(uint8_t d) { uint8_t s = SREG; cli(); CLKPR = 1 << CLKPCE; CLKPR = d; SREG = s; }
#define clock_prescale_get() (CLKPR & 15)
#endif
