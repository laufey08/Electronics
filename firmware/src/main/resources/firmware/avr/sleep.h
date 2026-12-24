#pragma once
#include <avr/interrupt.h>
#ifdef SMCR
#define __SLEEPREG SMCR
#define __SLEEPMASK (1 << SM0 | 1 << SM1 | 1 << SM2)
#else
#define __SLEEPREG MCUCR
#ifdef SM2
#define __SLEEPMASK (1 << SM0 | 1 << SM1 | 1 << SM2)
#else
#define __SLEEPMASK (1 << SM0 | 1 << SM1)
#endif
#endif
#define SLEEP_MODE_IDLE 0
#define SLEEP_MODE_ADC (1 << SM0)
#define SLEEP_MODE_PWR_DOWN (1 << SM1)
#ifdef SM2
#define SLEEP_MODE_PWR_SAVE (1 << SM0 | 1 << SM1)
#define SLEEP_MODE_STANDBY (1 << SM1 | 1 << SM2)
#define SLEEP_MODE_EXT_STANDBY (1 << SM0 | 1 << SM1 | 1 << SM2)
#endif
#define set_sleep_mode(mode) (__SLEEPREG = (__SLEEPREG & (uint8_t)~__SLEEPMASK) | (mode))
#define sleep_enable() (__SLEEPREG |= 1 << SE)
#define sleep_disable() (__SLEEPREG &= (uint8_t)~(1 << SE))
#define sleep_cpu() __sleep()
#define sleep_mode() do { sleep_enable(); sleep_cpu(); sleep_disable(); } while (0)
#define sleep_bod_disable() do { } while (0)
