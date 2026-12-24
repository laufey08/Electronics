#pragma once
#include <avr/interrupt.h>
#define ATOMIC_RESTORESTATE uint8_t __s = SREG
#define ATOMIC_FORCEON uint8_t __s = 128
#define ATOMIC_BLOCK(kind) for (kind, __go = (__cli(), 1); __go; __go = 0, SREG = __s)
