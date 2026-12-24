#pragma once
#include <builtin.h>
inline uint8_t __lower(uint8_t c) { return c >= 'A' && c <= 'Z' ? c + 32 : c; }
void* malloc(size_t n);
inline void* memcpy(void* to, const void* from, size_t n) { if (n) __copy(to, from, n); return to; }
inline void* memset(void* to, int v, size_t n) { uint8_t* d = (uint8_t*)to; uint8_t x = v; while (n--) *d++ = x; return to; }
inline void* memmove(void* to, const void* from, size_t n) { uint8_t* d = (uint8_t*)to; const uint8_t* s = (const uint8_t*)from; if (d <= s) return memcpy(to, from, n); d += n; s += n; while (n--) *--d = *--s; return to; }
inline int memcmp(const void* a, const void* b, size_t n) { const uint8_t* x = (const uint8_t*)a; const uint8_t* y = (const uint8_t*)b; for (; n; n--, x++, y++) if (*x != *y) return *x - *y; return 0; }
inline void* memchr(const void* a, int v, size_t n) { const uint8_t* x = (const uint8_t*)a; for (; n; n--, x++) if (*x == (uint8_t)v) return (void*)x; return NULL; }
inline size_t strlen(const char* s) { const char* p = s; while (*p) p++; return p - s; }
inline size_t strnlen(const char* s, size_t n) { size_t k = 0; while (k < n && s[k]) k++; return k; }
inline char* strcpy(char* to, const char* s) { char* d = to; while ((*d++ = *s++)) { } return to; }
inline char* strncpy(char* to, const char* s, size_t n) { char* d = to; for (; n; n--) { *d++ = *s; if (*s) s++; } return to; }
inline char* strcat(char* to, const char* s) { strcpy(to + strlen(to), s); return to; }
inline char* strncat(char* to, const char* s, size_t n) { char* d = to + strlen(to); while (n-- && *s) *d++ = *s++; *d = 0; return to; }
inline size_t strlcpy(char* to, const char* s, size_t n) { size_t l = strlen(s); if (n) { size_t k = l < n ? l : n - 1; memcpy(to, s, k); to[k] = 0; } return l; }
inline size_t strlcat(char* to, const char* s, size_t n) { size_t k = strnlen(to, n); return k + (k < n ? strlcpy(to + k, s, n - k) : strlen(s)); }
inline int strcmp(const char* a, const char* b) { for (;; a++, b++) { uint8_t x = *a, y = *b; if (x != y || !x) return x - y; } }
inline int strncmp(const char* a, const char* b, size_t n) { for (; n; n--, a++, b++) { uint8_t x = *a, y = *b; if (x != y || !x) return x - y; } return 0; }
inline int strcasecmp(const char* a, const char* b) { for (;; a++, b++) { uint8_t x = __lower(*a), y = __lower(*b); if (x != y || !x) return x - y; } }
inline int strncasecmp(const char* a, const char* b, size_t n) { for (; n; n--, a++, b++) { uint8_t x = __lower(*a), y = __lower(*b); if (x != y || !x) return x - y; } return 0; }
inline char* strchr(const char* s, int c) { for (;; s++) { if (*s == (char)c) return (char*)s; if (!*s) return NULL; } }
inline char* strrchr(const char* s, int c) { const char* r = NULL; for (;; s++) { if (*s == (char)c) r = s; if (!*s) return (char*)r; } }
inline char* strstr(const char* s, const char* f) { size_t n = strlen(f); for (;; s++) { if (!strncmp(s, f, n)) return (char*)s; if (!*s) return NULL; } }
inline size_t strspn(const char* s, const char* set) { size_t n = 0; while (s[n] && strchr(set, s[n])) n++; return n; }
inline size_t strcspn(const char* s, const char* set) { size_t n = 0; while (s[n] && !strchr(set, s[n])) n++; return n; }
inline char* strpbrk(const char* s, const char* set) { s += strcspn(s, set); return *s ? (char*)s : NULL; }
inline char* strtok_r(char* s, const char* set, char** at) { if (!s) s = *at; if (!s) return NULL; s += strspn(s, set); if (!*s) { *at = NULL; return NULL; } char* e = s + strcspn(s, set); if (*e) { *e = 0; *at = e + 1; } else *at = NULL; return s; }
inline char* strtok(char* s, const char* set) { static char* at; return strtok_r(s, set, &at); }
inline char* strsep(char** at, const char* set) { char* s = *at; if (!s) return NULL; char* e = s + strcspn(s, set); if (*e) { *e = 0; *at = e + 1; } else *at = NULL; return s; }
inline char* strdup(const char* s) { size_t n = strlen(s) + 1; char* d = (char*)malloc(n); if (d) memcpy(d, s, n); return d; }
inline char* strrev(char* s) { char* a = s; char* b = s + strlen(s); while (a < b) { char c = *a; *a++ = *--b; *b = c; } return s; }
inline char* strupr(char* s) { for (char* p = s; *p; p++) if (*p >= 'a' && *p <= 'z') *p -= 32; return s; }
inline char* strlwr(char* s) { for (char* p = s; *p; p++) *p = __lower(*p); return s; }
