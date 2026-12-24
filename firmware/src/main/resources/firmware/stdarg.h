#pragma once
typedef char* va_list;
#define va_start(l, last) ((l) = (char*)__varargs())
#define va_arg(l, t) (*(t*)(((l) += sizeof(t)) - sizeof(t)))
#define va_copy(a, b) ((a) = (b))
#define va_end(l) ((void)0)
