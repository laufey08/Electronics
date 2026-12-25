package bench.board

import bench.model.ExprException
import bench.sim.*
import kotlin.math.*

enum class Edge(val label: String) { RISING("Rising"), FALLING("Falling"), BOTH("Either way") }
enum class Repeat(val label: String) { AUTO("Auto"), NORMAL("Wait for trigger"), SINGLE("Once") }
/** Waits for a pulse by how long it lasts, and catches it at its end. */
enum class Pulse(val label: String) { OFF("Any edge"), SHORTER("Pulse shorter than"), LONGER("Pulse longer than") }
/** A trace: one of the four inputs, or with [math] a formula of them. */
data class Channel(val on: Boolean = true, /** Units of the trace for one square. */ val volts: Double = 1.0, /** Where zero is drawn, in divisions above the middle. */ val shift: Double = 0.0, /** Takes the steady part away. */ val ac: Boolean = false,
    /** A clamp that measures the current through the leg or wire at the probe, instead of the voltage there. */ val amps: Boolean = false, val math: String? = null) {
    /** The clicks of its knob. */ val steps get() = if (amps || math != null) ScopeSet.WIDE else ScopeSet.VOLTS
}
data class ScopeSet(val time: Double = 1e-3, val channels: List<Channel> = List(4) { Channel() }, val source: Int = 0, val level: Double = 0.0, val edge: Edge = Edge.RISING, val sweep: Repeat = Repeat.AUTO,
    /** How long after the trigger the middle of the screen is. */ val delay: Double = 0.0, /** Measures from the ground clip instead of the circuit's 0 V. */ val clip: Boolean = false, val pulse: Pulse = Pulse.OFF, val than: Double = 1e-3) {
    val window get() = time * DIVS
    fun name(i: Int) = if (i < INPUTS) "CH${i + 1}" else "M${i - INPUTS + 1}"
    fun unit(i: Int): String { val c = channels.getOrNull(i) ?: return ""; return c.math?.let { unitOf(it) } ?: if (c.amps) "A" else "V" }
    /** The unit of a formula where it is plain, nothing where it is not. */
    private fun unitOf(text: String): String { val t = text.lowercase().filterNot { it.isWhitespace() }; fun ch(n: String) = if (channels[n.toInt() - 1].amps) "A" else "V"
        Regex("ch([1-4])([*/])ch([1-4])").matchEntire(t)?.let { val (a, op, b) = it.destructured; return when (ch(a) + op + ch(b)) { "V*A", "A*V" -> "W"; "V/A" -> "Ω"; "A/V" -> "S"; "V*V" -> "V²"; "A*A" -> "A²"; else -> "" } }
        Regex("(integ|d|abs|lp|hp)\\((.*?)(,[0-9.a-z]+)?\\)").matchEntire(t)?.let { val u = unitOf(it.groupValues[2]); if (u.isNotEmpty()) return when (it.groupValues[1]) { "integ" -> u + "s"; "d" -> "$u/s"; else -> u } }
        return if (Regex("-?ch[1-4]([+-]ch[1-4])*").matches(t)) Regex("ch([1-4])").findAll(t).map { ch(it.groupValues[1]) }.toSet().singleOrNull() ?: "" else "" }
    companion object { const val DIVS = 10; const val ROWS = 8; /** Real inputs; what comes after them is calculated. */ const val INPUTS = 4; const val MOST = 8
        private fun steps(e: IntRange) = e.flatMap { k -> listOf(1, 2, 5).map { "${it}e$k".toDouble() } }
        /** 1, 2, 5 and so on, like the clicks of a real knob. */
        val TIMES = steps(-8..0); val VOLTS = steps(-3..1); val WIDE = steps(-9..6) }
}
/** What stands still on the screen: samples of every trace around the moment [zero] + [delay]. The times count from [zero], where the trigger was. */
class Capture(val zero: Double, val t: DoubleArray, val v: List<FloatArray?>, val triggered: Boolean, val delay: Double = 0.0, /** Why a formula gives nothing. */ val wrong: Map<Int, String> = emptyMap()) {
    /** The value of a trace at a moment, on the straight line between two samples. */
    fun at(ch: Int, x: Double): Double { val y = v.getOrNull(ch) ?: return Double.NaN; if (t.isEmpty() || x < t.first() || x > t.last()) return Double.NaN; var i = t.binarySearch(x); if (i >= 0) return y[i].toDouble(); i = -i - 1; return y[i - 1] + (y[i] - y[i - 1]) * ((x - t[i - 1]) / (t[i] - t[i - 1])) }
}
/** The numbers of one trace. What cannot be told is NaN. [top] and [base] are the levels where a square wave rests, without its overshoot. */
class Measured(val low: Double, val high: Double, val mean: Double, val rms: Double, /** NaN when nothing repeats. */ val hertz: Double, val top: Double = high, val base: Double = low, val rise: Double = Double.NaN, val fall: Double = Double.NaN, val plus: Double = Double.NaN, val minus: Double = Double.NaN, val area: Double = Double.NaN, /** When it passed its middle upwards. */ val ups: List<Double> = emptyList(), val downs: List<Double> = emptyList(), /** Moments of the highest and the lowest point. */ val highAt: Double = Double.NaN, val lowAt: Double = Double.NaN) { val swing get() = high - low; val amp get() = top - base
    /** How much later [b] rises than this, and the same in degrees of a period, from -180 to 180. */
    fun lag(b: Measured): Pair<Double, Double>? { val t = ups.getOrNull(ups.size / 2) ?: return null; val d = (b.ups.minByOrNull { abs(it - t) } ?: return null) - t; return d to (d * hertz * 360).IEEErem(360.0) } }
/** What can be read from a trace. A [unit] of null means the unit of the trace itself, "/s" that unit for each second and "·s" times a second. [of] gets the trace and the one it is compared with. */
enum class Gauge(val label: String, val unit: String?, val about: String, val of: (Measured, Measured?) -> Double) {
    FREQUENCY("Frequency", "Hz", "Periods in a second", { m, _ -> m.hertz }), PERIOD("Period", "s", "From one rise to the next", { m, _ -> 1 / m.hertz }), PP("pp", null, "Highest minus lowest", { m, _ -> m.swing }), AMPLITUDE("amp", null, "Top minus base", { m, _ -> m.amp }),
    MAX("max", null, "Highest point", { m, _ -> m.high }), MIN("min", null, "Lowest point", { m, _ -> m.low }), TOP("top", null, "Where the high level rests", { m, _ -> m.top }), BASE("base", null, "Where the low level rests", { m, _ -> m.base }), MID("mid", null, "Halfway between top and base", { m, _ -> (m.top + m.base) / 2 }),
    MEAN("avg", null, "Average over whole periods", { m, _ -> m.mean }), RMS("rms", null, "The steady value that would heat as much", { m, _ -> m.rms }), RIPPLE("rms, AC", null, "The same without the average", { m, _ -> sqrt(max(0.0, m.rms * m.rms - m.mean * m.mean)) }), CREST("Crest factor", "", "Highest point divided by the rms value", { m, _ -> max(abs(m.high), abs(m.low)) / m.rms }),
    PHASE("Phase", "°", "How far it runs behind the other trace, as a part of a period", { m, o -> o?.lag(m)?.second ?: Double.NaN }), DELAY("Delay", "s", "How much later it rises than the other trace", { m, o -> o?.lag(m)?.first ?: Double.NaN }),
    RISE("Rise time", "s", "From 10 % to 90 %", { m, _ -> m.rise }), FALL("Fall time", "s", "From 90 % to 10 %", { m, _ -> m.fall }), SLEW_UP("Slew rate up", "/s", "How fast it climbs between 10 % and 90 %", { m, _ -> 0.8 * m.amp / m.rise }), SLEW_DOWN("Slew rate down", "/s", "How fast it drops between 90 % and 10 %", { m, _ -> -0.8 * m.amp / m.fall }),
    PLUS("Width high", "s", "How long it stays above the middle", { m, _ -> m.plus }), MINUS("Width low", "s", "How long it stays below the middle", { m, _ -> m.minus }), DUTY("Duty", "%", "Share of a period above the middle", { m, _ -> m.plus * m.hertz * 100 }), DUTY_LOW("Duty low", "%", "Share of a period below the middle", { m, _ -> m.minus * m.hertz * 100 }),
    OVER("Overshoot", "%", "How far it swings past the top", { m, _ -> (m.high - m.top) / m.amp * 100 }), PRE("Undershoot", "%", "How far it swings below the base", { m, _ -> (m.base - m.low) / m.amp * 100 }), HIGH_AT("Time of max", "s", "When the highest point comes", { m, _ -> m.highAt }), LOW_AT("Time of min", "s", "When the lowest point comes", { m, _ -> m.lowAt }),
    RISES("Rising edges", "", "How often it passes the middle upwards", { m, _ -> m.ups.size.toDouble() }), FALLS("Falling edges", "", "How often it passes the middle downwards", { m, _ -> m.downs.size.toDouble() }), AREA("Area", "·s", "Added up over all that is shown", { m, _ -> m.area }), CYCLE("Area, period", "·s", "Added up over one period", { m, _ -> m.mean / m.hertz });
    fun name(u: String) = if (unit == null) (when (u) { "V" -> "V"; "A" -> "I"; "W" -> "P"; else -> "" }) + label else label
    fun say(m: Measured, u: String, other: Measured? = null): String { val x = of(m, other); if (!x.isFinite()) return "—"; val calm = if (unit == null && abs(x) < max(abs(m.high), abs(m.low)) * 1e-6) 0.0 else x
        return when (unit) { "%" -> "%.1f %%".format(x); "°" -> "%.1f°".format(x + 0.0); "" -> if (this == CREST) "%.2f".format(x) else "%.0f".format(x); "/s" -> bench.model.Units.format(x, "$u/s", 4); "·s" -> bench.model.Units.format(x, if (u.endsWith("/s")) u.dropLast(2) else u + "s", 4); else -> bench.model.Units.format(calm, unit ?: u, 4) } }
}

/** The memory and the trigger of an oscilloscope with four inputs. The ground clip is recorded beside them, so it can still be chosen when time stands still. Times come straight from the simulator, so steps are uneven; everything here weighs them by their length. */
class Scope(private val size: Int = 1 shl 17) {
    private val t = DoubleArray(size); private val v = Array(5) { FloatArray(size) }; private var n = 0L; private var cutFor: ScopeSet? = null; private var cutAt = 0L; private var gap = false
    var shot: Capture? = null; private set
    /** True after a single sweep or [hold], until [arm] is called. Nothing is recorded meanwhile, so all of it can be looked at. */
    var held = false; private set
    val last get() = if (n == 0L) Double.NaN else t[((n - 1) % size).toInt()]
    fun add(time: Double, read: (Int) -> Float) { if (held) return; if (gap || n > 0 && time < last) { n = 0; gap = false }; val i = (n % size).toInt(); t[i] = time; for (c in 0..4) v[c][i] = read(c); n++ }
    fun clear() { n = 0; shot = null; held = false; gap = false }
    fun arm() { if (held) gap = true; held = false; shot = null }
    fun hold() { held = shot != null }
    /** An input measures something else from now on. */
    fun forget(c: Int) { v[c].fill(Float.NaN); if (!held) shot = null }
    private fun at(k: Long) = (k % size).toInt()
    private fun first(time: Double): Long { var lo = max(0, n - size); var hi = n; while (lo < hi) { val m = (lo + hi) / 2; if (t[at(m)] < time) lo = m + 1 else hi = m }; return lo }

    private val oldest get() = t[at(max(0, n - size))]
    private fun volts(s: ScopeSet, c: Int, k: Long) = if (s.clip && !s.channels[c].amps) v[c][at(k)] - v[4][at(k)] else v[c][at(k)]
    /** How far the picture can be moved without running out of recorded signal. */
    fun reach(s: ScopeSet): ClosedRange<Double> { val c = shot ?: return 0.0..0.0; if (n < 2) return 0.0..0.0; val after = if (held) last - c.zero - s.window / 2 else (last - oldest) / 2; return min(0.0, oldest - c.zero + s.window / 2)..max(0.0, after) }

    /** Looks for the newest trigger with a full screen around the moment that is shown. Waiting costs nothing, so call it for every picture. */
    fun sweep(s: ScopeSet): Capture? { val z = shot; if (n < 2 || z != null && s == cutFor && (held || n == cutAt)) return z; if (held && z != null) return cut(s, z.zero, z.triggered).also { shot = it }
        val half = s.window / 2; val late = max(0.0, s.delay); val end = first(last - half - late); val from = max(first(max(oldest + max(0.0, half - s.delay), last - half - late - max(4 * s.window, 0.05))), max(0, n - size) + 1)
        val lo = run { var m = Float.MAX_VALUE; var x = -Float.MAX_VALUE; for (k in from until end) { val y = volts(s, s.source, k); if (y < m) m = y; if (y > x) x = y }; if (x > m) (x - m) * 0.03 else 0.0 }
        /** When the signal passes the level between two samples, if it does. A real edge comes from clearly on the other side; ripple on top of the level is not one. */
        fun edge(k: Long, up: Boolean): Double { val a = volts(s, s.source, k - 1).toDouble(); val b = volts(s, s.source, k).toDouble(); if (!(if (up) a < s.level && b >= s.level else a > s.level && b <= s.level)) return Double.NaN
            var j = k - 1; val far = if (up) s.level - lo else s.level + lo; while (j >= from - 1 && volts(s, s.source, j).let { if (up) it < s.level && it > far else it > s.level && it < far }) j--
            if (j >= from - 1 && !volts(s, s.source, j).let { if (up) it <= far else it >= far }) return Double.NaN; val x = t[at(k - 1)]; val y = t[at(k)]; return if (b == a) y else x + (y - x) * (s.level - a) / (b - a) }
        val any = s.pulse == Pulse.OFF; val ups = if (any) s.edge != Edge.FALLING else s.edge != Edge.RISING; val downs = if (any) s.edge != Edge.RISING else s.edge != Edge.FALLING
        var k = end - 1; var found = Double.NaN
        while (k >= from) { val rose = if (ups) edge(k, true) else Double.NaN; val x = if (rose.isNaN() && downs) edge(k, false) else rose; if (x.isNaN()) { k--; continue }; if (any) { found = x; break }
            var j = k - 1; var began = Double.NaN; while (j >= from && began.isNaN()) began = edge(j--, rose.isNaN()); if (began.isNaN()) break; if ((x - began > s.than) == (s.pulse == Pulse.LONGER)) { found = x; break }; k = j + 1 }
        if (!found.isNaN()) { shot = cut(s, found, true); if (s.sweep == Repeat.SINGLE) held = true } else if (s.sweep == Repeat.AUTO) shot = cut(s, last - half - late, false)
        cutAt = n; return shot }
    private fun cut(s: ScopeSet, zero: Double, hit: Boolean): Capture { cutFor = s; val delay = max(s.delay, min(0.0, oldest - zero + s.window / 2)); val a = max(max(0, n - size), first(zero + delay - s.window / 2) - 1); val b = min(n, first(zero + delay + s.window / 2) + 1); val m = max(0, b - a).toInt()
        val x = DoubleArray(m) { t[at(a + it)] - zero }; val wrong = HashMap<Int, String>(); val real = List(ScopeSet.INPUTS) { c -> if (!s.channels[c].on && s.channels.none { it.math != null }) null else FloatArray(m) { volts(s, c, a + it) }.takeIf { y -> y.any { it.isFinite() } } }
        val from = object : Inputs(x) { override fun input(i: Int) = real[i]?.let { y -> DoubleArray(m) { y[it].toDouble() } } ?: throw ExprException("CH${i + 1} has no signal") }
        return Capture(zero, x, s.channels.mapIndexed { i, c -> if (!c.on) null else if (c.math == null) real[i] else if (m < 2) null else try { val r = Trace.eval(c.math, from).re; FloatArray(m) { r[it].toFloat() }.takeIf { y -> y.any { it.isFinite() } } } catch (e: ExprException) { wrong[i] = e.message ?: "This cannot be calculated"; null } }, hit, delay, wrong) }

    /** Lets formulas name the inputs. */
    private abstract class Inputs(override val x: DoubleArray) : TraceSource { override val xName = "time"; override fun voltage(net: String): Vec? = null
        override fun current(ref: String, terminal: String?): Vec? = null
        override fun power(ref: String): Vec? = null
        abstract fun input(i: Int): DoubleArray
        override fun other(name: String) = Regex("ch([1-4])").matchEntire(name)?.let { Vec(input(it.groupValues[1].toInt() - 1)) } }

    companion object {
        /** What is wrong with a formula, or null. */
        fun check(text: String): String? = if (text.isBlank()) "Type a formula" else try { Trace.eval(text, object : Inputs(doubleArrayOf(0.0, 1.0)) { override fun input(i: Int) = doubleArrayOf(1.0, 2.0) }); null } catch (e: ExprException) { e.message ?: "This cannot be calculated" }
        /** Where a trace ends up between the middle row and the edges, half a row of it always in sight. One that is already further out can only come back. */
        fun shift(k: Channel, m: Measured?, to: Double): Double { val off = if (k.ac) m?.mean ?: 0.0 else 0.0; val edge = ScopeSet.ROWS / 2 - 0.5; val lo = -edge - ((m?.high ?: 0.0) - off) / k.volts; val hi = edge - ((m?.low ?: 0.0) - off) / k.volts; return to.coerceIn(min(lo, k.shift), max(hi, k.shift)) }
        /** -1 below the screen, 1 above it, 0 in sight. */
        fun out(k: Channel, m: Measured): Int { val off = if (k.ac) m.mean else 0.0; val edge = ScopeSet.ROWS / 2; return if ((m.low - off) / k.volts + k.shift > edge) 1 else if ((m.high - off) / k.volts + k.shift < -edge) -1 else 0 }
        /** The numbers of any curve, such as one from the results of a run. */
        fun measure(x: DoubleArray, y: DoubleArray) = measure(Capture(0.0, x, listOf(FloatArray(y.size) { y[it].toFloat() }), true), 0)
        fun measure(c: Capture, ch: Int): Measured? { val y = c.v.getOrNull(ch) ?: return null; val x = c.t; if (x.size < 3) return null; var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE; for (a in y) { if (a < lo) lo = a; if (a > hi) hi = a }; if (hi < lo) return null
            val mid = (lo + hi) / 2.0; val gap = (hi - lo) * 0.1; val ups = ArrayList<Double>(); val upAt = ArrayList<Int>(); val downs = ArrayList<Double>(); val downAt = ArrayList<Int>(); var low = false; var high = false
            fun pass(i: Int, v: Double) = x[i - 1] + (x[i] - x[i - 1]) * (v - y[i - 1]) / (y[i] - y[i - 1])
            for (i in 1 until y.size) { if (y[i - 1] < mid - gap) low = true; if (y[i - 1] > mid + gap) high = true; if (low && y[i - 1] < mid && y[i] >= mid) { ups += pass(i, mid); upAt += i; low = false }; if (high && y[i - 1] > mid && y[i] <= mid) { downs += pass(i, mid); downAt += i; high = false } }
            // Averages over whole periods, or a half-finished one would tilt them. The histogram finds the levels where the signal rests.
            val whole = ups.size > 1; val a = if (whole) ups.first() else x.first(); val b = if (whole) ups.last() else x.last(); var sum = 0.0; var sq = 0.0; var len = 0.0; var area = 0.0; val stay = DoubleArray(BINS); val sums = DoubleArray(BINS)
            for (i in 1 until y.size) { val m = (y[i] + y[i - 1]) / 2.0; val all = x[i] - x[i - 1]; area += m * all; if (hi > lo && abs(y[i] - y[i - 1]) < gap) { val k = ((m - lo) / (hi - lo) * BINS).toInt().coerceIn(0, BINS - 1); stay[k] += all; sums[k] += m * all }
                if (x[i] > a && x[i - 1] < b) { val dt = min(x[i], b) - max(x[i - 1], a); sum += m * dt; sq += (y[i].toDouble() * y[i] + y[i].toDouble() * y[i - 1] + y[i - 1].toDouble() * y[i - 1]) / 3 * dt; len += dt } }; if (len <= 0) return null
            fun rest(r: IntRange, other: Double): Double { val k = r.maxBy { stay[it] }; return if (stay[k] * BINS > 3 * (x.last() - x.first())) sums[k] / stay[k] else other }
            val base = rest(0 until BINS / 2, lo.toDouble()); val top = rest(BINS / 2 until BINS, hi.toDouble()); val moves = hi - lo > 1e-9 + abs(mid) * 1e-4; fun mean(l: List<Double>) = if (l.isEmpty() || !moves) Double.NaN else l.average()
            /** How long the steps [at] these samples take from one level to another. */
            fun ramp(at: List<Int>, from: Double, to: Double): Double { val s = if (to > from) 1 else -1; return mean(at.mapNotNull { i -> var p = i; while (p > 0 && s * (y[p] - from) > 0) p--; var q = i; while (q < y.size && s * (y[q] - to) < 0 && s * (y[q] - from) > 0) q++; if (s * (y[p] - from) > 0 || q == y.size || s * (y[q] - to) < 0) null else pass(q, to) - pass(p + 1, from) }) }
            val l10 = base + (top - base) * 0.1; val l90 = base + (top - base) * 0.9
            return Measured(lo.toDouble(), hi.toDouble(), sum / len, sqrt(sq / len), if (whole && moves) (ups.size - 1) / (b - a) else Double.NaN, top, base, ramp(upAt, l10, l90), ramp(downAt, l90, l10), mean(ups.mapNotNull { u -> downs.firstOrNull { it > u }?.minus(u) }), mean(downs.mapNotNull { d -> ups.firstOrNull { it > d }?.minus(d) }), area, if (moves) ups else emptyList(), if (moves) downs else emptyList(), x[y.indexOfFirst { it == hi }], x[y.indexOfFirst { it == lo }]) }
        private const val BINS = 128

        /** The tones in a trace: peak values, the steady part left out. */
        fun spectrum(c: Capture, ch: Int, window: Fourier.Window = Fourier.Window.HANN): Spectrum? { val y = c.v.getOrNull(ch) ?: return null; if (y.size < 8 || y.any { !it.isFinite() }) return null; val m = y.average(); return Fourier.spectrum(c.t, DoubleArray(y.size) { y[it] - m }, window, 8192) }
        /** The strongest tones: frequency and peak value. A tone between two steps spreads over both, so its energy is added up again. */
        fun tones(s: Spectrum, window: Fourier.Window = Fourier.Window.HANN, most: Int = 5): List<Pair<Double, Double>> { val a = s.amp; val top = a.maxOrNull() ?: return emptyList(); if (top <= 0) return emptyList()
            return (3 until a.size - 3).filter { i -> a[i] > top * 0.003 && (1..3).all { a[i] > a[i - it] && a[i] >= a[i + it] } }.sortedByDescending { a[it] }.take(most).map { i -> val l = ln(a[i - 1].coerceAtLeast(1e-30)); val m = ln(a[i]); val r = ln(a[i + 1].coerceAtLeast(1e-30)); val d = (l - r) / (l - 2 * m + r) / 2
                (s.freq[i] + d.coerceIn(-0.5, 0.5) * s.freq[1]) to sqrt((max(1, i - 5)..min(a.size - 1, i + 5)).sumOf { a[it] * a[it] } / window.spread) } }
        /** Scale and place for one trace: so many [rows] high around a [centre]. */
        fun fit(c: Channel, q: Measured, rows: Double = ScopeSet.ROWS * 0.75, centre: Double = 0.0): Channel { val reach = max(q.swing, max(abs(q.high), abs(q.low)) * 0.2).coerceAtLeast(c.steps.first()); val v = c.steps.firstOrNull { it * rows >= reach } ?: c.steps.last(); return c.copy(volts = v, shift = Math.round((centre - (q.low + q.high) / 2 / v) * 10) / 10.0) }
        /** Settings that show the signal well: two or three periods across, three quarters of the height. */
        fun auto(s: ScopeSet, seen: List<Measured?>): ScopeSet { val real = seen.take(ScopeSet.INPUTS); val first = real.indexOfFirst { it != null && it.swing > (abs(it.high) + abs(it.low)) * 1e-6 }.takeIf { it >= 0 } ?: real.indexOfFirst { it != null }.takeIf { it >= 0 } ?: return s; val m = seen[first]!!
            val time = if (m.hertz.isNaN()) s.time else ScopeSet.TIMES.firstOrNull { it * ScopeSet.DIVS >= 2.5 / m.hertz } ?: 1.0; val used = seen.count { it != null }; var k = 0
            return s.copy(time = time, delay = 0.0, source = first, level = (m.low + m.high) / 2, channels = s.channels.mapIndexed { i, c -> val q = seen.getOrNull(i) ?: return@mapIndexed c; fit(c, q, ScopeSet.ROWS * 0.75 / used, ScopeSet.ROWS / 2.0 - ScopeSet.ROWS * (k++ + 0.5) / used) }) }
    }
}

/** Averages of one signal between two readings, for the multimeter. */
class Tally { private var last = Double.NaN; private var sum = 0.0; private var sq = 0.0; private var len = 0.0; private var x = 0.0
    fun add(t: Double, v: Double) { if (!last.isNaN() && t > last) { val dt = t - last; sum += v * dt; sq += v * v * dt; len += dt }; last = t; x = v }
    val time get() = len; val mean get() = if (len > 0) sum / len else x; /** The part that changes, as an effective value. */ val ripple get() = if (len > 0) sqrt(max(0.0, sq / len - mean * mean)) else 0.0
    fun reset() { sum = 0.0; sq = 0.0; len = 0.0 } }
