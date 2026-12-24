#pragma once
#include <avr/interrupt.h>
#define WDTO_15MS 0
#define WDTO_30MS 1
#define WDTO_60MS 2
#define WDTO_120MS 3
#define WDTO_250MS 4
#define WDTO_500MS 5
#define WDTO_1S 6
#define WDTO_2S 7
#define WDTO_4S 8
#define WDTO_8S 9
#define wdt_reset() __wdr()
#ifdef WDTCSR
#define __WDTREG WDTCSR
#else
#define __WDTREG WDTCR
#endif
#ifdef WDCE
#define __WDTCHANGE (1 << WDCE | 1 << WDE)
#else
#define __WDTCHANGE (1 << WDTOE | 1 << WDE)
#endif
#ifdef MCUSR
#define __RESETREG MCUSR
#else
#define __RESETREG MCUCSR
#endif
inline void __wdt_set(uint8_t v) { uint8_t s = SREG; cli(); wdt_reset(); __WDTREG = __WDTCHANGE; __WDTREG = v; SREG = s; }
#define wdt_enable(t) __wdt_set(1 << WDE | ((t) & 8 ? 32 : 0) | ((t) & 7))
#ifdef WDRF
inline void wdt_disable() { __RESETREG &= (uint8_t)~(1 << WDRF); __wdt_set(0); }
#else
inline void wdt_disable() { __wdt_set(0); }
#endif
