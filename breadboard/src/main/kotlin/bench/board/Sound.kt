package bench.board

import kotlin.math.*

/** Finds the pitch of what drives a buzzer or speaker, from one rise through the middle to the next. */
class Pitch { private var hi = Double.NaN; private var lo = 0.0; private var up = false; private var risen = Double.NaN; private var last = Double.NaN; private var before = 0.0; private var now = 0.0; private var period = 0.0
    fun add(t: Double, x: Double) { if (hi.isNaN() || t < last) { hi = x; lo = x; up = false; risen = Double.NaN; period = 0.0; last = t; before = x; now = t; return }
        // The highest and the lowest value are forgotten slowly, so that a change of the middle is followed.
        val k = min(1.0, (t - last) / if (period > 0) (4 * period).coerceIn(0.01, 0.15) else 0.02); hi = max(x, hi - (hi - lo) * k); lo = min(x, lo + (hi - lo) * k); val mid = (hi + lo) / 2; val band = (hi - lo) * 0.2
        if (!up && x > mid + band && hi > lo) { up = true; val at = if (x > before) last + (t - last) * ((mid + band - before) / (x - before)).coerceIn(0.0, 1.0) else t
            if (!risen.isNaN()) { val p = at - risen; period = if (period > 0 && abs(p / period - 1) < 0.3) period * 0.8 + p * 0.2 else p }; risen = at } else if (up && x < mid - band) up = false
        last = t; before = x; now = t }
    /** 0 when nothing swings any more. */
    val hertz get() = if (period <= 0 || risen.isNaN() || now - risen > max(0.05, 3 * period)) 0.0 else 1 / period }

/** Mixes the tones of all buzzers. Pitch and loudness glide, because a jump would click. */
class Mixer(private val rate: Int) { private class Voice(var hertz: Double, var phase: Double = 0.0, var gain: Double = 0.0, var goal: Double = 0.0)
    private val voices = HashMap<Any, Voice>()
    /** What should be heard from now on: pitch in hertz and loudness from 0 to 1. */
    @Synchronized fun set(all: Map<Any, Pair<Double, Double>>) { voices.values.forEach { it.goal = 0.0 }; for ((id, v) in all) { val (f, g) = v; if (f < LOW || f > rate * 0.45 || g <= 0) continue; val o = voices.getOrPut(id) { Voice(f) }; o.hertz = f; o.goal = g.coerceAtMost(1.0) } }
    /** Fills [out] and says whether anything can be heard. */
    @Synchronized fun fill(out: ShortArray): Boolean { val slope = 1.0 / (rate * 0.005); val part = 0.35 / max(1, voices.size)
        for (i in out.indices) { var s = 0.0; for (v in voices.values) { v.gain += (v.goal - v.gain).coerceIn(-slope, slope); v.phase += v.hertz / rate; if (v.phase >= 1) v.phase -= 1.0; val a = v.phase * 2 * PI
                // A buzzer sounds hollow: odd overtones, as far as the ear and the sample rate go.
                s += v.gain * (sin(a) + (if (3 * v.hertz < rate * 0.45) sin(3 * a) / 3 else 0.0) + if (5 * v.hertz < rate * 0.45) sin(5 * a) / 5 else 0.0) }
            out[i] = (s * part * Short.MAX_VALUE).roundToInt().coerceIn(-32767, 32767).toShort() }
        voices.values.removeAll { it.gain <= 0 && it.goal <= 0 }; return voices.isNotEmpty() }
    companion object { /** Below this the ear hears clicks, not a tone. */ const val LOW = 30.0; /** An active buzzer makes its own tone. 2.3 kHz is typical. */ const val OWN = 2300.0 } }
