#pragma once
#include <builtin.h>
#define INT8_MAX 127
#define INT8_MIN (-128)
#define UINT8_MAX 255
#define INT16_MAX 32767
#define INT16_MIN (-32767 - 1)
#define UINT16_MAX 65535U
#define INT32_MAX 2147483647L
#define INT32_MIN (-2147483647L - 1)
#define UINT32_MAX 4294967295UL
#define INT64_MAX 9223372036854775807LL
#define INT64_MIN (-9223372036854775807LL - 1)
#define UINT64_MAX 18446744073709551615ULL
#define SIZE_MAX 65535U
#define UINT8_C(x) x
#define UINT16_C(x) x##U
#define UINT32_C(x) x##UL
#define UINT64_C(x) x##ULL
#define INT8_C(x) x
#define INT16_C(x) x
#define INT32_C(x) x##L
#define INT64_C(x) x##LL
typedef int8_t int_least8_t; typedef uint8_t uint_least8_t; typedef int16_t int_least16_t; typedef uint16_t uint_least16_t; typedef int32_t int_least32_t; typedef uint32_t uint_least32_t;
typedef int8_t int_fast8_t; typedef uint8_t uint_fast8_t; typedef int16_t int_fast16_t; typedef uint16_t uint_fast16_t; typedef int32_t int_fast32_t; typedef uint32_t uint_fast32_t;
typedef int16_t intptr_t; typedef uint16_t uintptr_t; typedef int64_t intmax_t; typedef uint64_t uintmax_t;
