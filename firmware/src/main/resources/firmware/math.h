// Mathematics in single precision, as on the real chip, where double is no longer than float. The coefficients were fitted for BENCH.
#pragma once
#include <builtin.h>
#define M_PI 3.14159265358979323846
#define M_PI_2 1.57079632679489661923
#define M_PI_4 0.78539816339744830962
#define M_1_PI 0.31830988618379067154
#define M_2_PI 0.63661977236758134308
#define M_E 2.7182818284590452354
#define M_LN2 0.69314718055994530942
#define M_LN10 2.30258509299404568402
#define M_LOG2E 1.4426950408889634074
#define M_LOG10E 0.43429448190325182765
#define M_SQRT2 1.41421356237309504880
#define M_SQRT1_2 0.70710678118654752440
#define M_2_SQRTPI 1.12837916709551257390
#define INFINITY __bits(0x7F800000UL)
#define NAN __bits(0x7FC00000UL)
#define HUGE_VAL INFINITY
inline float __bits(uint32_t u) { return *(float*)&u; }
inline uint32_t __tobits(float f) { return *(uint32_t*)&f; }
inline int isnan(double x) { return (__tobits(x) & 0x7FFFFFFFUL) > 0x7F800000UL; }
inline int isinf(double x) { uint32_t u = __tobits(x); return u == 0x7F800000UL ? 1 : u == 0xFF800000UL ? -1 : 0; }
inline int isfinite(double x) { return (__tobits(x) & 0x7F800000UL) != 0x7F800000UL; }
inline int signbit(double x) { return __tobits(x) >> 31; }
inline double copysign(double x, double y) { return __bits((__tobits(x) & 0x7FFFFFFFUL) | (__tobits(y) & 0x80000000UL)); }
inline double fabs(double x) { return __bits(__tobits(x) & 0x7FFFFFFFUL); }
inline double fmin(double a, double b) { return isnan(a) || b < a ? b : a; }
inline double fmax(double a, double b) { return isnan(a) || b > a ? b : a; }
inline double fdim(double a, double b) { return a > b ? a - b : 0; }
inline double fma(double a, double b, double c) { return a * b + c; }
inline double square(double x) { return x * x; }
// Cuts off the digits after the point.
inline double trunc(double x) { uint32_t u = __tobits(x); uint8_t e = u >> 23; if (e < 127) return __bits(u & 0x80000000UL); if (e >= 150) return x; return __bits(u & (0xFFFFFFFFUL << (150 - e))); }
inline double floor(double x) { double t = trunc(x); return t > x ? t - 1 : t; }
inline double ceil(double x) { double t = trunc(x); return t < x ? t + 1 : t; }
inline double round(double x) { double t = trunc(x); double d = fabs(x - t); return d >= 0.5 ? t + copysign(1, x) : t; }
inline long lround(double x) { return (long)round(x); }
inline long lrint(double x) { double t = trunc(x); double d = fabs(x - t); long n = (long)t; return d > 0.5 || (d == 0.5 && (n & 1)) ? n + (x < 0 ? -1 : 1) : n; }
inline double rint(double x) { return fabs(x) >= 8388608.0 ? x : copysign(lrint(x), x); }
inline double modf(double x, double* whole) { double t = trunc(x); *whole = t; return isinf(x) ? 0 : copysign(x - t, x); }
inline double frexp(double x, int* e) { uint32_t u = __tobits(x); uint8_t k = u >> 23; if (k == 0) { *e = 0; return x; } if (k == 255) { *e = 0; return x; } *e = (int)k - 126; return __bits((u & 0x807FFFFFUL) | 0x3F000000UL); }
inline double ldexp(double x, int n) { uint32_t u = __tobits(x); uint8_t k = u >> 23; if (k == 0 || k == 255) return x; int e = k + n; if (e <= 0) return __bits(u & 0x80000000UL); if (e >= 255) return __bits((u & 0x80000000UL) | 0x7F800000UL); return __bits((u & 0x807FFFFFUL) | (uint32_t)e << 23); }
#define scalbn ldexp
// Subtracts y again and again, but in large steps: exact.
inline double fmod(double x, double y) {
    uint32_t a = __tobits(x) & 0x7FFFFFFFUL, b = __tobits(y) & 0x7FFFFFFFUL, s = __tobits(x) & 0x80000000UL; if (b == 0 || a >= 0x7F800000UL || b > 0x7F800000UL) return NAN; if (a < b) return x; if (b < 0x00800000UL) return NAN;
    int ea = a >> 23, eb = b >> 23; a = (a & 0x7FFFFFUL) | 0x800000UL; b = (b & 0x7FFFFFUL) | 0x800000UL; for (; ea > eb; ea--) { if (a >= b) a -= b; a <<= 1; } if (a >= b) a -= b; if (!a) return __bits(s); while (!(a & 0x800000UL)) { a <<= 1; eb--; } if (eb <= 0) return __bits(s); return __bits(s | (uint32_t)eb << 23 | (a & 0x7FFFFFUL));
}
inline double sqrt(double x) {
    uint32_t u = __tobits(x); if (u == 0 || u == 0x80000000UL || u >= 0x7F800000UL) return u == 0x7F800000UL || (u & 0x7FFFFFFFUL) == 0 ? x : NAN; int e = (int)(u >> 23) - 127; uint32_t m = (u & 0x7FFFFFUL) | 0x800000UL; if (e & 1) { m <<= 1; e--; } e /= 2;
    m <<= 1; uint32_t q = 0, s = 0; for (uint32_t r = 0x01000000UL; r; r >>= 1) { uint32_t t = s + r; if (t <= m) { s = t + r; m -= t; q += r; } m <<= 1; } if (m) q += q & 1; return __bits((q >> 1) + ((uint32_t)(e + 126) << 23));
}
inline double cbrt(double x) { if (x == 0 || !isfinite(x)) return x; uint32_t u = __tobits(x) & 0x7FFFFFFFUL; float a = __bits(u); float y = __bits(u / 3 + 709921077UL); for (uint8_t i = 0; i < 3; i++) y = (2 * y + a / (y * y)) / 3; return copysign(y, x); }
inline double hypot(double a, double b) { a = fabs(a); b = fabs(b); if (a < b) { double t = a; a = b; b = t; } if (a == 0 || isinf(a)) return a; b /= a; return a * sqrt(1 + b * b); }
// Turns the angle back into -45 to 45 degrees and says in which quarter it was.
inline uint8_t __quarter(float* x) { float a = *x; float n = floor(a * 0.636619772f + 0.5f); float r = ((a - n * 1.5703125f) - n * 4.83751297e-4f) - n * 7.54978995e-8f; *x = r; return (uint8_t)((long)n & 3); }
inline float __sinp(float x) { float z = x * x; return x + x * z * (-0.166666549f + z * (0.00833217814f + z * -0.000195172979f)); }
inline float __cosp(float x) { float z = x * x; return 1 - (0.5f * z - z * z * (0.0416666469f + z * (-0.00138873675f + z * 2.44384497e-05f))); }
inline double sin(double v) { if (!isfinite(v)) return NAN; float x = v; if (x == 0) return x; uint8_t q = __quarter(&x); float r = q & 1 ? __cosp(x) : __sinp(x); return q & 2 ? -r : r; }
inline double cos(double v) { if (!isfinite(v)) return NAN; float x = v; uint8_t q = __quarter(&x); float r = q & 1 ? __sinp(x) : __cosp(x); return q == 1 || q == 2 ? -r : r; }
inline double tan(double v) { if (!isfinite(v)) return NAN; float x = v; if (x == 0) return x; uint8_t q = __quarter(&x); float s = __sinp(x), c = __cosp(x); return q & 1 ? -c / s : s / c; }
inline double exp(double v) {
    float x = v; if (isnan(x)) return x; if (x > 88.7228394f) return INFINITY; if (x < -87.3365402f) return 0; int n = (int)floor(x * 1.44269504f + 0.5f); x = (x - n * 0.693359375f) + n * 2.12194440e-4f;
    float y = 1 + (x + x * x * (0.499999921f + x * (0.166664202f + x * (0.0416682256f + x * (0.00837481578f + x * 0.00138368419f))))); if (n > 127) { y *= 2; n--; } return ldexp(y, n);
}
inline double log(double v) {
    float x = v; if (isnan(x)) return x; if (x == 0) return -INFINITY; if (x < 0) return NAN; if (isinf(x)) return x; int e; float m = frexp(x, &e); if (m < 0.707106781f) { m *= 2; e--; }
    float f = m - 1; float s = f / (2 + f); float z = s * s; float r = f - (0.5f * f * f - s * (0.5f * f * f + z * (0.666666656f + z * (0.400003352f + z * (0.285373083f + z * 0.235821555f))))); return e * 0.693359375f + (r - e * 2.12194440e-4f);
}
inline double log10(double x) { return log(x) * 0.434294482f; }
inline double log2(double x) { int e; if (x > 0 && isfinite(x) && frexp(x, &e) == 0.5) return e - 1; return log(x) * 1.44269504f; }
inline double pow(double x, double y) {
    if (y == 0 || x == 1) return 1; if (isnan(x) || isnan(y)) return NAN; bool whole = trunc(y) == y; bool odd = whole && fabs(y) < 16777216.0 && ((long)y & 1);
    if (x == 0) return y < 0 ? (odd ? copysign(INFINITY, x) : INFINITY) : (odd ? x : 0); if (x < 0 && !whole && isfinite(y)) return NAN;
    if (whole && fabs(y) <= 32) { uint8_t n = fabs(y); float r = 1, b = x; for (; n; n >>= 1) { if (n & 1) r *= b; if (n > 1) b *= b; } return y < 0 ? 1 / r : r; }
    float r = exp(y * log(fabs(x))); return x < 0 && odd ? -r : r;
}
inline double atan(double v) {
    float x = fabs(v); if (isnan(x)) return v; float base = 0; if (x > 2.41421356f) { base = 1.57079633f; x = -1 / x; } else if (x > 0.414213562f) { base = 0.785398163f; x = (x - 1) / (x + 1); }
    float z = x * x; float r = base + (x + x * z * (-0.333329552f + z * (0.199779257f + z * (-0.138798463f + z * 0.0806029805f)))); return copysign(r, v);
}
inline double atan2(double y, double x) {
    if (isnan(x) || isnan(y)) return NAN; if (y == 0) return signbit(x) ? copysign(M_PI, y) : y; if (x == 0) return copysign(M_PI_2, y); if (isinf(x) && isinf(y)) return copysign(x > 0 ? M_PI_4 : 3 * M_PI_4, y);
    double r = atan(fabs(y / x)); if (x < 0) r = M_PI - r; return copysign(r, y);
}
inline float __asinp(float x) { float z = x * x; return x + x * z * (0.166667539f + z * (0.0749524178f + z * (0.0454770971f + z * (0.0241476119f + z * 0.0422185461f)))); }
inline double asin(double v) { float x = fabs(v); if (!(x <= 1)) return NAN; float r = x > 0.5f ? 1.57079633f - 2 * __asinp(sqrt((1 - x) / 2)) : __asinp(x); return copysign(r, v); }
inline double acos(double v) { float x = fabs(v); if (!(x <= 1)) return NAN; if (x > 0.5f) { float r = 2 * __asinp(sqrt((1 - x) / 2)); return v < 0 ? 3.14159265f - r : r; } return 1.57079633f - __asinp(v); }
inline double sinh(double x) { if (fabs(x) < 0.5) { double z = x * x; return x + x * z * (0.166666667f + z * (0.00833333333f + z * 0.000198412698f)); } double e = exp(fabs(x) - 0.693147181f); return copysign(e - 0.25f / e, x); }
inline double cosh(double x) { double e = exp(fabs(x) - 0.693147181f); return e + 0.25f / e; }
inline double tanh(double x) { double a = fabs(x); if (a > 9) return copysign(1, x); if (a < 0.5) return sinh(x) / cosh(x); double e = exp(2 * a); return copysign(1 - 2 / (e + 1), x); }
#define sinf sin
#define cosf cos
#define tanf tan
#define asinf asin
#define acosf acos
#define atanf atan
#define atan2f atan2
#define expf exp
#define logf log
#define log10f log10
#define log2f log2
#define powf pow
#define sqrtf sqrt
#define cbrtf cbrt
#define fabsf fabs
#define floorf floor
#define ceilf ceil
#define roundf round
#define truncf trunc
#define fmodf fmod
#define fminf fmin
#define fmaxf fmax
#define hypotf hypot
#define lroundf lround
#define sinhf sinh
#define coshf cosh
#define tanhf tanh
#define modff modf
#define frexpf frexp
#define ldexpf ldexp
