// The string, stdlib, stdio, ctype and eeprom functions.
#include "speak.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <ctype.h>
#include <avr/pgmspace.h>
#include <avr/eeprom.h>
#include <util/crc16.h>
static int put(char c, FILE*) { out(c); return 0; }
static FILE o;
static int up(const void* a, const void* b) { return *(const int*)a - *(const int*)b; }
const char hello[] PROGMEM = "flash %d %s %S\n"; const char inner[] PROGMEM = "deep"; const int table[] PROGMEM = {5, 6, 7}; const char* const names[] PROGMEM = {hello, inner};
uint16_t EEMEM saved; uint8_t EEMEM block[4];
static int sg(int x) { return x < 0 ? -1 : x > 0; }
int main() {
    begin(); fdev_setup_stream(&o, put, NULL, _FDEV_SETUP_WRITE); stdout = &o;
    printf("%d|%5d|%-5d|%05d|%+d|% d|%u|%x|%X|%#x|%o|%c|%s|%%\n", 42, 42, 42, 42, 42, 42, 65535u, 0xBEE, 0xBEE, 255, 8, 'x', "text");
    printf("%ld|%10ld|%-10ld|%010ld|%lu|%lx|%08lX\n", -123456L, -123456L, -123456L, -123456L, 4000000000UL, 0xDEADBEEFUL, 0xBEEFUL);
    printf("%.3d|%8.3d|%-8.3d|%10s|%-10s|%.2s|\n", 7, 7, 7, "ab", "ab", "abcdef");
    printf_P(PSTR("pstr %d\n"), -32768); printf_P(hello, 3, "ram", inner);
    char b[60]; int n = snprintf(b, 10, "%s-%d", "longertext", 5); printf("%d [%s]\n", n, b); n = sprintf(b, "%d,%d", 1, -2); printf("%d [%s]\n", n, b);
    puts("puts"); putchar('p'); putchar('\n');
    int x, y; char w[12]; long l; unsigned u; n = sscanf("12 -34 word 0x1F 99999", "%d %d %11s %x %ld", &x, &y, w, &u, &l); printf("%d: %d %d %s %u %ld\n", n, x, y, w, u, l); n = sscanf("7,8;9", "%d,%d;%d", &x, &y, &n); printf("%d %d %d\n", x, y, n); n = sscanf("abc", "%d", &x); printf("%d\n", n);
    printf("%d %ld %ld %lu %d\n", atoi("  -42x"), atol("1234567"), strtol("0x7f", NULL, 0), strtoul("777", NULL, 8), atoi("")); char* end; l = strtol("12abc", &end, 10); printf("%ld %s\n", l, end); l = strtol("zz", &end, 36); printf("%ld [%s]\n", l, end); l = strtol("99999999999", NULL, 10); printf("%ld\n", l);
    printf("%s %s %s %s %s\n", itoa(-255, b, 10), itoa(255, b + 10, 16), utoa(65535u, b + 20, 2), ltoa(-70000L, b + 40, 10), ultoa(4000000000UL, b + 48, 16));
    strcpy(b, "one"); strcat(b, " two"); strncat(b, " three", 3); printf("%s %d %d\n", b, (int)strlen(b), (int)strnlen(b, 4)); strncpy(b, "ab", 5); h1(b[2]); h1(b[4]); nl();
    printf("%d %d %d %d %d\n", sg(strcmp("a", "b")), sg(strcmp("b", "a")), strcmp("a", "a"), sg(strncmp("abc", "abd", 2)), sg(strcasecmp("HeLLo", "hEllO"))); strcpy(b, "a,b;;c"); for (char* t = strtok(b, ",;"); t; t = strtok(NULL, ",;")) printf("<%s>", t); nl();
    strcpy(b, "find the needle"); printf("%d %d %d %s\n", (int)(strstr(b, "need") - b), (int)(strchr(b, 't') - b), (int)(strrchr(b, 'e') - b), strstr(b, "zzz") ? "?" : "none"); printf("%d %d %s\n", (int)strspn("aabbc", "ab"), (int)strcspn("hello", "l"), strpbrk("hello", "lo")); memmove(b + 2, b, 6); b[8] = 0; printf("%s\n", b); memset(b, 'q', 3); b[3] = 0; printf("%s %d\n", b, sg(memcmp("ab", "ac", 2))); printf("%s %s %s\n", strupr(strcpy(b, "MiXed")), strlwr(strcpy(b + 10, "MiXed")), strrev(strcpy(b + 20, "MiXed")));
    int a[9] = {5, -3, 9, 0, 22, -100, 7, 7, 1}; qsort(a, 9, sizeof(int), up); for (int i = 0; i < 9; i++) printf("%d ", a[i]); int k = 22; int* f = (int*)bsearch(&k, a, 9, sizeof(int), up); printf("at %d\n", (int)(f - a));
    char* p = (char*)malloc(20); char* q = (char*)malloc(30); strcpy(p, "heap"); strcpy(q, "more"); printf("%s %s %d\n", p, q, (int)(q - p)); free(p); char* r = (char*)malloc(10); printf("%d\n", r == p); p = (char*)malloc(6); printf("%d\n", (int)(p - r)); free(q); free(p); free(r); p = (char*)calloc(8, 2); printf("%d %d\n", p[0] + p[15], p == r); p = (char*)realloc(p, 40); printf("%d\n", p != NULL); printf("%d\n", malloc(30000) == NULL);
    for (int c = 0; c < 128; c++) { uint8_t m = (isalpha(c) ? 1 : 0) | (isdigit(c) ? 2 : 0) | (isspace(c) ? 4 : 0) | (isupper(c) ? 8 : 0) | (ispunct(c) ? 16 : 0) | (isxdigit(c) ? 32 : 0) | (isprint(c) ? 64 : 0) | (iscntrl(c) ? 128 : 0); hexn(m, 2); hexn(toupper(c), 2); hexn(tolower(c), 2); } nl();
    srand(5); for (int i = 0; i < 5; i++) printf("%d ", rand()); srandom(5); for (int i = 0; i < 3; i++) printf("%ld ", random()); printf("%d %ld\n", abs(-5), labs(-70000L)); div_t d = div(17, -5); printf("%d %d\n", d.quot, d.rem);
    printf("%d %d %s\n", pgm_read_word(&table[1]), (int)strlen_P(hello), strcpy_P(b, (const char*)pgm_read_word(&names[1]))); printf("%d %d\n", strcmp_P("deep", inner), sg(strcmp_P("deeq", inner)));
    eeprom_write_word(&saved, 0xBEEF); eeprom_write_byte(block, 7); eeprom_update_byte(block + 1, 9); uint8_t z[4]; eeprom_read_block(z, block, 2); printf("%x %d %d %d\n", eeprom_read_word(&saved), z[0], z[1], eeprom_read_byte(block + 3));
    uint16_t c1 = 0xFFFF, c2 = 0, c3 = 0xFFFF; uint8_t c4 = 0; for (uint8_t i = 0; i < 20; i++) { c1 = _crc16_update(c1, i); c2 = _crc_xmodem_update(c2, i); c3 = _crc_ccitt_update(c3, i); c4 = _crc_ibutton_update(c4, i); } printf("%x %x %x %x\n", c1, c2, c3, c4);
    for (float v = -3; v < 40000; v = v * -7.3f + .1f) { dtostrf(v, 10, 3, b); printf("[%s]", b); dtostrf(v, -9, 0, b); printf("[%s]", b); } nl(); dtostrf(.006, 1, 2, b); printf("%s ", b); dtostrf(999.999, 1, 2, b); printf("%s ", b); dtostrf(1e9, 1, 1, b); printf("%s ", b); h4((uint32_t)(atof("3.25") * 100)); h4((uint32_t)(strtod("-1.5e3x", &end) * -1)); printf("%s\nend\n", end); for (;;);
}
