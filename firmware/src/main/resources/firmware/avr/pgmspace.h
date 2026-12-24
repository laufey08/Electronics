// Constants that stay in the flash instead of taking up memory.
#pragma once
#include <builtin.h>
#include <string.h>
#define PROGMEM __attribute__((progmem))
#define PSTR(s) __pstr(s)
#define PGM_P const char*
#define PGM_VOID_P const void*
typedef char prog_char;
#define pgm_read_byte_near(p) __lpm1(p)
#define pgm_read_word_near(p) __lpm2(p)
#define pgm_read_dword_near(p) __lpm4(p)
#define pgm_read_float_near(p) __lpmf(p)
#define pgm_read_ptr_near(p) ((void*)__lpm2(p))
#define pgm_read_byte(p) __lpm1(p)
#define pgm_read_word(p) __lpm2(p)
#define pgm_read_dword(p) __lpm4(p)
#define pgm_read_float(p) __lpmf(p)
#define pgm_read_ptr(p) ((void*)__lpm2(p))
#ifdef RAMPZ
#define pgm_read_byte_far(p) __elpm1((uint16_t)((uint32_t)(p) >> 16), (uint16_t)(uint32_t)(p))
#endif
inline void* memcpy_P(void* to, const void* from, size_t n) { if (n) __copyflash(to, from, n); return to; }
inline int memcmp_P(const void* a, const void* b, size_t n) { const uint8_t* x = (const uint8_t*)a; const uint8_t* y = (const uint8_t*)b; for (; n; n--, x++, y++) { uint8_t c = pgm_read_byte(y); if (*x != c) return *x - c; } return 0; }
inline size_t strlen_P(const char* s) { const char* p = s; while (pgm_read_byte(p)) p++; return p - s; }
inline char* strcpy_P(char* to, const char* s) { char* d = to; while ((*d++ = pgm_read_byte(s++))) { } return to; }
inline char* strncpy_P(char* to, const char* s, size_t n) { char* d = to; char c = 1; for (; n; n--) { if (c) c = pgm_read_byte(s++); *d++ = c; } return to; }
inline char* strcat_P(char* to, const char* s) { strcpy_P(to + strlen(to), s); return to; }
inline size_t strlcpy_P(char* to, const char* s, size_t n) { size_t l = strlen_P(s); if (n) { size_t k = l < n ? l : n - 1; memcpy_P(to, s, k); to[k] = 0; } return l; }
inline int strcmp_P(const char* a, const char* b) { for (;; a++, b++) { uint8_t x = *a, y = pgm_read_byte(b); if (x != y || !x) return x - y; } }
inline int strncmp_P(const char* a, const char* b, size_t n) { for (; n; n--, a++, b++) { uint8_t x = *a, y = pgm_read_byte(b); if (x != y || !x) return x - y; } return 0; }
inline int strcasecmp_P(const char* a, const char* b) { for (;; a++, b++) { uint8_t x = __lower(*a), y = __lower(pgm_read_byte(b)); if (x != y || !x) return x - y; } }
inline char* strstr_P(const char* s, const char* f) { size_t n = strlen_P(f); for (;; s++) { if (!strncmp_P(s, f, n)) return (char*)s; if (!*s) return NULL; } }
