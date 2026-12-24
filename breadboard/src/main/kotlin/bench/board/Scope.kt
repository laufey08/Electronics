package bench.board

import kotlin.math.*

enum class Edge { RISING, FALLING }
enum class Repeat(val label: String) { AUTO("Auto"), NORMAL("Wait for trigger"), SINGLE("Once") }
data class Channel(val on: Boolean = true, val volts: Double = 1.0, /** Where zero is drawn, in divisions above the middle. */ val shift: Double = 0.0, /** Takes the steady part away. */ val ac: Boolean = false)
data class ScopeSet(val time: Double = 1e-3, val channels: List<Channel> = List(4) { Channel() }, val source: Int = 0, val level: Double = 0.0, val edge: Edge = Edge.RISING, val sweep: Repeat = Repeat.AUTO,
    /** How long after the trigger the middle of the screen is. */ val delay: Double = 0.0, /** Measures from the ground clip instead of the circuit's 0 V. */ val clip: Boolean = false) {
    val window get() = time * DIVS
    companion object { const val DIVS = 10; const val ROWS = 8
        /** 1, 2, 5 and so on, like the clicks of a real knob. */
        val TIMES = (-8..0).flatMap { e -> listOf(1, 2, 5).map { "${it}e$e".toDouble() } }; val VOLTS = (-3..1).flatMap { e -> listOf(1, 2, 5).map { "${it}e$e".toDouble() } } }
}
/** What stands still on the screen: samples of every channel around the moment [zero] + [delay]. The times count from [zero], where the trigger was. */
class Capture(val zero: Double, val t: DoubleArray, val v: List<FloatArray?>, val triggered: Boolean, val delay: Double = 0.0)
class Measured(val low: Double, val high: Double, val mean: Double, val rms: Double, /** NaN when nothing repeats. */ val hertz: Double) { val swing get() = high - low }

/** The memory and the trigger of a four-channel oscilloscope. The ground clip is recorded beside the channels, so it can still be chosen when time stands still. Times come straight from the simulator, so steps are uneven; everything here weighs them by their length. */
class Scope(private val size: Int = 1 shl 17) {
    private val t = DoubleArray(size); private val v = Array(5) { FloatArray(size) }; private var n = 0L; private var moved = 0.0
    var shot: Capture? = null; private set
    /** True after a single sweep, until [arm] is called. */
    var held = false; private set
    val last get() = if (n == 0L) Double.NaN else t[((n - 1) % size).toInt()]
    fun add(time: Double, read: (Int) -> Float) { if (n > 0 && time < last) n = 0; val i = (n % size).toInt(); t[i] = time; for (c in 0..4) v[c][i] = read(c); n++ }
    fun clear() { n = 0; shot = null; held = false }
    fun arm() { held = false; shot = null }
    private fun at(k: Long) = (k % size).toInt()
    private fun first(time: Double): Long { var lo = max(0, n - size); var hi = n; while (lo < hi) { val m = (lo + hi) / 2; if (t[at(m)] < time) lo = m + 1 else hi = m }; return lo }

    private val oldest get() = t[at(max(0, n - size))]
    private fun volts(s: ScopeSet, c: Int, k: Long) = if (s.clip) v[c][at(k)] - v[4][at(k)] else v[c][at(k)]
    /** How far the picture can be moved without running out of recorded signal. */
    fun reach(s: ScopeSet): ClosedRange<Double> { val c = shot ?: return 0.0..0.0; if (n < 2) return 0.0..0.0; val after = if (held) last - c.zero - s.window / 2 else (last - oldest) / 2; return min(0.0, oldest - c.zero + s.window / 2)..max(0.0, after) }

    /** Looks for the newest trigger with a full screen around the moment that is shown. Waiting costs nothing, so call it for every picture. */
    fun sweep(s: ScopeSet): Capture? { val z = shot; if (held && z != null && n > 1 && s.delay != moved && oldest <= z.zero + s.delay - s.window / 2) shot = cut(s, z.zero, z.triggered); if (held || n < 2) return shot
        val half = s.window / 2; val late = max(0.0, s.delay); val end = first(last - half - late); val from = max(first(max(oldest + max(0.0, half - s.delay), last - half - late - max(4 * s.window, 0.05))), max(0, n - size) + 1)
        val lo = run { var m = Float.MAX_VALUE; var x = -Float.MAX_VALUE; for (k in from until end) { val y = volts(s, s.source, k); if (y < m) m = y; if (y > x) x = y }; if (x > m) (x - m) * 0.03 else 0.0 }; val up = s.edge == Edge.RISING
        var k = end - 1; var found = Double.NaN
        while (k >= from) { val a = volts(s, s.source, k - 1).toDouble(); val b = volts(s, s.source, k).toDouble(); val cross = if (up) a < s.level && b >= s.level else a > s.level && b <= s.level
            // A real edge comes from clearly on the other side; ripple on top of the level is not one.
            if (cross) { var j = k - 1; val far = if (up) s.level - lo else s.level + lo; while (j >= from - 1 && volts(s, s.source, j).let { if (up) it < s.level && it > far else it > s.level && it < far }) j--
                if (j < from - 1 || volts(s, s.source, j).let { if (up) it <= far else it >= far }) { val x = t[at(k - 1)]; val y = t[at(k)]; found = if (b == a) y else x + (y - x) * (s.level - a) / (b - a); break } }
            k-- }
        if (!found.isNaN()) { shot = cut(s, found, true); if (s.sweep == Repeat.SINGLE) held = true } else if (s.sweep == Repeat.AUTO) shot = cut(s, last - half - late, false)
        return shot }
    private fun cut(s: ScopeSet, zero: Double, hit: Boolean): Capture { moved = s.delay; val delay = max(s.delay, min(0.0, oldest - zero + s.window / 2)); val a = max(max(0, n - size), first(zero + delay - s.window / 2) - 1); val b = min(n, first(zero + delay + s.window / 2) + 1); val m = max(0, b - a).toInt()
        return Capture(zero, DoubleArray(m) { t[at(a + it)] - zero }, List(4) { c -> if (!s.channels[c].on) null else FloatArray(m) { volts(s, c, a + it) }.takeIf { x -> x.any { it.isFinite() } } }, hit, delay) }

    companion object {
        /** Where a trace ends up between the middle row and the edges, half a row of it always in sight. One that is already further out can only come back. */
        fun shift(k: Channel, m: Measured?, to: Double): Double { val off = if (k.ac) m?.mean ?: 0.0 else 0.0; val edge = ScopeSet.ROWS / 2 - 0.5; val lo = -edge - ((m?.high ?: 0.0) - off) / k.volts; val hi = edge - ((m?.low ?: 0.0) - off) / k.volts; return to.coerceIn(min(lo, k.shift), max(hi, k.shift)) }
        /** -1 below the screen, 1 above it, 0 in sight. */
        fun out(k: Channel, m: Measured): Int { val off = if (k.ac) m.mean else 0.0; val edge = ScopeSet.ROWS / 2; return if ((m.low - off) / k.volts + k.shift > edge) 1 else if ((m.high - off) / k.volts + k.shift < -edge) -1 else 0 }
        fun measure(c: Capture, ch: Int): Measured? { val y = c.v.getOrNull(ch) ?: return null; val x = c.t; if (x.size < 3) return null; var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE; for (a in y) { if (a < lo) lo = a; if (a > hi) hi = a }
            val mid = (lo + hi) / 2.0; val gap = (hi - lo) * 0.1; val ups = ArrayList<Double>(); var low = false
            for (i in 1 until y.size) { if (y[i] < mid - gap) low = true; if (low && y[i - 1] < mid && y[i] >= mid) { ups += x[i - 1] + (x[i] - x[i - 1]) * (mid - y[i - 1]) / (y[i] - y[i - 1]); low = false } }
            // Averages over whole periods, or a half-finished one would tilt them.
            val a = ups.firstOrNull()?.takeIf { ups.size > 1 } ?: x.first(); val b = ups.lastOrNull()?.takeIf { ups.size > 1 } ?: x.last(); var sum = 0.0; var sq = 0.0; var len = 0.0
            for (i in 1 until y.size) if (x[i] > a && x[i - 1] < b) { val dt = min(x[i], b) - max(x[i - 1], a); val m = (y[i] + y[i - 1]) / 2.0; sum += m * dt; sq += m * m * dt; len += dt }; if (len <= 0) return null
            return Measured(lo.toDouble(), hi.toDouble(), sum / len, sqrt(sq / len), if (ups.size > 1 && hi - lo > 1e-6 + abs(mid) * 1e-4) (ups.size - 1) / (b - a) else Double.NaN) }
        /** Settings that show the signal well: two or three periods across, three quarters of the height. */
        fun auto(s: ScopeSet, seen: List<Measured?>): ScopeSet { val first = seen.indexOfFirst { it != null && it.swing > 1e-6 }.takeIf { it >= 0 } ?: seen.indexOfFirst { it != null }.takeIf { it >= 0 } ?: return s; val m = seen[first]!!
            val time = if (m.hertz.isNaN()) s.time else ScopeSet.TIMES.firstOrNull { it * ScopeSet.DIVS >= 2.5 / m.hertz } ?: 1.0; val used = seen.count { it != null }; var k = 0
            return s.copy(time = time, delay = 0.0, source = first, level = (m.low + m.high) / 2, channels = s.channels.mapIndexed { i, c -> val q = seen[i] ?: return@mapIndexed c; val rows = ScopeSet.ROWS * 0.75 / used; val reach = max(q.swing, max(abs(q.high), abs(q.low)) * 0.2).coerceAtLeast(1e-3); val v = ScopeSet.VOLTS.firstOrNull { it * rows >= reach } ?: ScopeSet.VOLTS.last(); val centre = ScopeSet.ROWS / 2.0 - ScopeSet.ROWS * (k++ + 0.5) / used; c.copy(volts = v, shift = Math.round((centre - (q.low + q.high) / 2 / v) * 10) / 10.0) }) }
    }
}

/** Averages of one signal between two readings, for the multimeter. */
class Tally { private var last = Double.NaN; private var sum = 0.0; private var sq = 0.0; private var len = 0.0; private var x = 0.0
    fun add(t: Double, v: Double) { if (!last.isNaN() && t > last) { val dt = t - last; sum += v * dt; sq += v * v * dt; len += dt }; last = t; x = v }
    val time get() = len; val mean get() = if (len > 0) sum / len else x; /** The part that changes, as an effective value. */ val ripple get() = if (len > 0) sqrt(max(0.0, sq / len - mean * mean)) else 0.0
    fun reset() { sum = 0.0; sq = 0.0; len = 0.0 } }
