/*
 * BENCH: out goes to 1 when in rises past high, and back to 0 when it falls past low.
 *
 * An ordinary behavioural source only sees the crossing at whatever time the solver happens to stop,
 * so a timer whose capacitor discharges quickly would run slow. Here a step that overshoots the threshold
 * is thrown away and repeated, ending on the crossing itself.
 * The change starts after the step that found it, so the output never jumps while the solver is iterating.
 */
#include <math.h>

#define TOLERANCE 1e-3   /* overshoot allowed, as a fraction of high - low */

typedef struct { double level, from, since, input; } Edge;

void cm_bench_edge(ARGS)
{
    double in = INPUT(in), low = INPUT(low), high = INPUT(high), t_edge = PARAM(t_edge);
    double span = fmax(fabs(high - low), 1e-9);
    Edge *now, *old;

    if (INIT) cm_analog_alloc(0, sizeof(Edge));
    now = (Edge *) cm_analog_get_ptr(0, 0);

    if (ANALYSIS == MIF_DC) {
        /* A free-running oscillator has no steady state, so give the solver a smooth curve to settle on. */
        double x = (in - 0.5 * (low + high)) / (0.1 * span), th = tanh(x), slope = 0.5 * (1 - th * th) / (0.1 * span);
        now->from = OUTPUT(out) = 0.5 + 0.5 * th;
        now->level = now->from > 0.5; now->since = 0; now->input = in;
        PARTIAL(out, in) = slope; PARTIAL(out, low) = PARTIAL(out, high) = -0.5 * slope;
    } else if (ANALYSIS == MIF_TRAN) {
        double part, room, before;
        old = (Edge *) cm_analog_get_ptr(0, 1);
        part = fmin(fmax((TIME - old->since) / t_edge, 0), 1);
        OUTPUT(out) = old->from + (old->level - old->from) * part;
        PARTIAL(out, in) = PARTIAL(out, low) = PARTIAL(out, high) = 0;

        *now = *old; now->input = in;
        room   = old->level > 0.5 ? in - low : high - in;
        before = old->level > 0.5 ? old->input - low : high - old->input;
        if (room < 0) {
            double start = T(1), cross = start + (TIME - start) * before / (before - room);
            if (room < -TOLERANCE * span && before > 0 && cross - start > 1e-12 && TIME - cross > 1e-12)
                cm_analog_set_temp_bkpt(cross);
            else {
                now->from = OUTPUT(out); now->level = 1 - old->level; now->since = TIME;
                cm_analog_set_perm_bkpt(TIME + t_edge);
            }
        }
    } else OUTPUT(out) = 0;
}
