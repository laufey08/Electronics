#pragma once
#include <builtin.h>
typedef int ptrdiff_t;
#define offsetof(t, m) ((size_t)&((t*)0)->m)
