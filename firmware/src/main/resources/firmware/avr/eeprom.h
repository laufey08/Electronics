// The memory that keeps its contents without power.
#pragma once
#include <avr/interrupt.h>
#define EEMEM __attribute__((section(".eeprom")))
#define eeprom_is_ready() (!(EECR & 2))
#define eeprom_busy_wait() do { } while (!eeprom_is_ready())
inline uint8_t eeprom_read_byte(const uint8_t* p) { eeprom_busy_wait(); EEAR = (uint16_t)p; EECR |= 1; return EEDR; }
inline void eeprom_write_byte(uint8_t* p, uint8_t v) { eeprom_busy_wait(); uint8_t s = SREG; cli(); EEAR = (uint16_t)p; EEDR = v; EECR |= 4; EECR |= 2; SREG = s; }
inline void eeprom_update_byte(uint8_t* p, uint8_t v) { if (eeprom_read_byte(p) != v) eeprom_write_byte(p, v); }
inline void eeprom_read_block(void* to, const void* from, size_t n) { uint8_t* d = (uint8_t*)to; const uint8_t* s = (const uint8_t*)from; while (n--) *d++ = eeprom_read_byte(s++); }
inline void eeprom_write_block(const void* from, void* to, size_t n) { const uint8_t* s = (const uint8_t*)from; uint8_t* d = (uint8_t*)to; while (n--) eeprom_write_byte(d++, *s++); }
inline void eeprom_update_block(const void* from, void* to, size_t n) { const uint8_t* s = (const uint8_t*)from; uint8_t* d = (uint8_t*)to; while (n--) eeprom_update_byte(d++, *s++); }
inline uint16_t eeprom_read_word(const uint16_t* p) { uint16_t x; eeprom_read_block(&x, p, 2); return x; }
inline uint32_t eeprom_read_dword(const uint32_t* p) { uint32_t x; eeprom_read_block(&x, p, 4); return x; }
inline float eeprom_read_float(const float* p) { float x; eeprom_read_block(&x, p, 4); return x; }
inline void eeprom_write_word(uint16_t* p, uint16_t v) { eeprom_write_block(&v, p, 2); }
inline void eeprom_write_dword(uint32_t* p, uint32_t v) { eeprom_write_block(&v, p, 4); }
inline void eeprom_write_float(float* p, float v) { eeprom_write_block(&v, p, 4); }
inline void eeprom_update_word(uint16_t* p, uint16_t v) { eeprom_update_block(&v, p, 2); }
inline void eeprom_update_dword(uint32_t* p, uint32_t v) { eeprom_update_block(&v, p, 4); }
inline void eeprom_update_float(float* p, float v) { eeprom_update_block(&v, p, 4); }
