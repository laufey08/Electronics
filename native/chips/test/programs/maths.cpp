// The functions of math.h; the last bits may differ, so the results are rounded to five figures.
#include "speak.h"
#include <math.h>
#include <stdlib.h>
static void say5(float x) { if (isnan(x)) { text("nan "); return; } if (isinf(x)) { text(x < 0 ? "-inf " : "inf "); return; } if (x < 0) { out('-'); x = -x; } int e = 0; if (x == 0) { text("0 "); return; } while (x >= 10) { x /= 10; e++; } while (x < 1) { x *= 10; e--; } long n = (long)(x * 10000 + .5f); char b[12]; ltoa(n, b, 10); text(b); out('e'); itoa(e, b, 10); text(b); out(' '); }
int main() {
    begin(); float v[] = {0, .001f, .1f, .5f, .7f, 1, 1.5f, 2, 3.14159f, 4.7f, 10, 33.3f, 100, 1234.5f, 99999, -.001f, -.3f, -.9f, -1, -2.5f, -7, -42.42f, -300};
    for (uint8_t i = 0; i < sizeof v / sizeof *v; i++) { float x = v[i]; say5(x); say5(sin(x)); say5(cos(x)); if (fabs(cos(x)) > .01) say5(tan(x)); say5(atan(x)); say5(asin(x)); say5(acos(x)); say5(sqrt(x)); say5(exp(x / 5)); say5(log(x)); say5(log10(x)); say5(sinh(x / 10)); say5(cosh(x / 10)); say5(tanh(x)); say5(cbrt(x)); say5(floor(x)); say5(ceil(x)); say5(round(x)); say5(trunc(x)); say5(fabs(x)); say5(square(x)); h4(lround(x)); nl(); }
    for (uint8_t i = 0; i < 23; i += 2) for (uint8_t j = 0; j < 23; j += 3) { say5(pow(v[i], v[j] / 9)); say5(pow(v[i], (int)v[j] % 5)); say5(atan2(v[i], v[j])); say5(hypot(v[i], v[j])); say5(fmod(v[i], v[j])); say5(fmin(v[i], v[j])); say5(fmax(v[i], v[j])); nl(); }
    int e; float m = frexp(1234.5f, &e); say5(m); h2(e); say5(ldexp(.75f, 5)); double w; m = modf(-3.25f, &w); say5(m); say5(w); h1(signbit(-0.f)); say5(copysign(2, -1)); text("\nend\n"); for (;;);
}
