#pragma once
#include <builtin.h>
inline uint16_t _crc16_update(uint16_t c, uint8_t b) { c ^= b; for (uint8_t i = 0; i < 8; i++) c = c & 1 ? c >> 1 ^ 0xA001 : c >> 1; return c; }
inline uint16_t _crc_xmodem_update(uint16_t c, uint8_t b) { c ^= (uint16_t)b << 8; for (uint8_t i = 0; i < 8; i++) c = c & 0x8000 ? c << 1 ^ 0x1021 : c << 1; return c; }
inline uint16_t _crc_ccitt_update(uint16_t c, uint8_t b) { c ^= b; for (uint8_t i = 0; i < 8; i++) c = c & 1 ? c >> 1 ^ 0x8408 : c >> 1; return c; }
inline uint8_t _crc_ibutton_update(uint8_t c, uint8_t b) { c ^= b; for (uint8_t i = 0; i < 8; i++) c = c & 1 ? c >> 1 ^ 0x8C : c >> 1; return c; }
inline uint8_t _crc8_ccitt_update(uint8_t c, uint8_t b) { c ^= b; for (uint8_t i = 0; i < 8; i++) c = c & 128 ? c << 1 ^ 7 : c << 1; return c; }
