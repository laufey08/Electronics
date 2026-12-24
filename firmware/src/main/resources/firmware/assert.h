#pragma once
#ifdef NDEBUG
#define assert(x) ((void)0)
#else
#include <stdlib.h>
#define assert(x) ((x) ? (void)0 : abort())
#endif
