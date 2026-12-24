// The registers and bits of the chip are known to the compiler from the chip's own description.
#pragma once
#include <builtin.h>
#define _BV(bit) (1 << (bit))
#define _SFR_BYTE(r) (r)
#define _SFR_MEM_ADDR(r) ((uint16_t)&(r))
#define _SFR_IO_ADDR(r) ((uint16_t)&(r) - 32)
#define _SFR_IO8(a) (*(volatile uint8_t*)((a) + 32))
#define _SFR_IO16(a) (*(volatile uint16_t*)((a) + 32))
#define _SFR_MEM8(a) (*(volatile uint8_t*)(a))
#define _SFR_MEM16(a) (*(volatile uint16_t*)(a))
#define bit_is_set(r, b) ((r) & _BV(b))
#define bit_is_clear(r, b) (!((r) & _BV(b)))
#define loop_until_bit_is_set(r, b) do { } while (bit_is_clear(r, b))
#define loop_until_bit_is_clear(r, b) do { } while (bit_is_set(r, b))
