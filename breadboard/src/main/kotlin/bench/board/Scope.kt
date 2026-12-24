package bench.board

import kotlin.math.*

enum class Edge { RISING, FALLING }
enum class Repeat(val label: String) { AUTO("Auto"), NORMAL("Wait for trigger"), SINGLE("Once") }
data class Channel(val on: Boolean = true, val volts: Double = 1.0, /** Where zero is drawn, in divisions above the middle. */ val shift: Double = 0.0, /** Takes the steady part away. */ val ac: Boolean = false)
data class ScopeSet(val time: Double = 1e-3, val channels: List<Channel> = List(4) { Channel() }, val source: Int = 0, val level: Double = 0.0, val edge: Edge = Edge.RISING, val sweep: Repeat = Repeat.AUTO) {
    val window get() = time * DIVS
    companion object { const val DIVS = 10; const val ROWS = 8
        /** 1, 2, 5 and so on, like the clicks of a real knob. */
        val TIMES = (-8..0).flatMap { e -> listOf(1, 2, 5).map { "${it}e$e".toDouble() } }; val VOLTS = (-3..1).flatMap { e -> listOf(1, 2, 5).map { "${it}e$e".toDouble() } } }
}
/** What stands still on the screen: samples of every channel around [zero], the moment of the trigger, which is drawn in the middle. */
class Capture(val zero: Double, val t: DoubleArray, val v: List<FloatArray?>, val triggered: Boolean)
class Measured(val low: Double, val high: Double, val mean: Double, val rms: Double, /** NaN when nothing repeats. */ val hertz: Double) { val swing get() = high - low }

/** The memory and the trigger of a four-channel oscilloscope. Times come straight from the simulator, so steps are uneven; everything here weighs them by their length. */
class Scope(private val size: Int = 1 shl 17) {
    private val t = DoubleArray(size); private val v = Array(4) { FloatArray(size) }; private var n = 0L
    var shot: Capture? = null; private set
    /** True after a single sweep, until [arm] is called. */
    var held = false; private set
    val last get() = if (n == 0L) Double.NaN else t[((n - 1) % size).toInt()]
    fun add(time: Double, read: (Int) -> Float) { if (n > 0 && time < last) n = 0; val i = (n % size).toInt(); t[i] = time; for (c in 0..3) v[c][i] = read(c); n++ }
    fun clear() { n = 0; shot = null; held = false }
    fun arm() { held = false; shot = null }
    private fun at(k: Long) = (k % size).toInt()
    private fun first(time: Double): Long { var lo = max(0, n - size); var hi = n; while (lo < hi) { val m = (lo + hi) / 2; if (t[at(m)] < time) lo = m + 1 else hi = m }; return lo }

    /** Looks for the newest trigger with half a screen on both sides. Waiting costs nothing, so call it for every picture. */
    fun sweep(s: ScopeSet): Capture? { if (held || n < 2) return shot; val half = s.window / 2; val c = v[s.source]; val oldest = t[at(max(0, n - size))]; val end = first(last - half); val from = max(first(max(oldest + half, last - half - max(4 * s.window, 0.05))), max(0, n - size) + 1)
        val lo = c.let { a -> var m = Float.MAX_VALUE; var x = -Float.MAX_VALUE; for (k in from until end) { val y = a[at(k)]; if (y < m) m = y; if (y > x) x = y }; if (x > m) (x - m) * 0.03 else 0.0 }; val up = s.edge == Edge.RISING
        var k = end - 1; var found = Double.NaN
        while (k >= from) { val a = c[at(k - 1)].toDouble(); val b = c[at(k)].toDouble(); val cross = if (up) a < s.level && b >= s.level else a > s.level && b <= s.level
            // A real edge comes from clearly on the other side; ripple on top of the level is not one.
            if (cross) { var j = k - 1; val far = if (up) s.level - lo else s.level + lo; while (j >= from - 1 && (if (up) c[at(j)] < s.level && c[at(j)] > far else c[at(j)] > s.level && c[at(j)] < far)) j--
                if (j < from - 1 || (if (up) c[at(j)] <= far else c[at(j)] >= far)) { val x = t[at(k - 1)]; val y = t[at(k)]; found = if (b == a) y else x + (y - x) * (s.level - a) / (b - a); break } }
            k-- }
        if (!found.isNaN()) { shot = cut(s, found, true); if (s.sweep == Repeat.SINGLE) held = true } else if (s.sweep == Repeat.AUTO) shot = cut(s, last - half, false)
        return shot }
    private fun cut(s: ScopeSet, zero: Double, hit: Boolean): Capture { val a = max(max(0, n - size), first(zero - s.window / 2) - 1); val b = min(n, first(zero + s.window / 2) + 1); val m = (b - a).toInt()
        return Capture(zero, DoubleArray(m) { t[at(a + it)] - zero }, List(4) { c -> if (!s.channels[c].on) null else FloatArray(m) { v[c][at(a + it)] }.takeIf { x -> x.any { it.isFinite() } } }, hit) }

    companion object {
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
            return s.copy(time = time, source = first, level = (m.low + m.high) / 2, channels = s.channels.mapIndexed { i, c -> val q = seen[i] ?: return@mapIndexed c; val rows = ScopeSet.ROWS * 0.75 / used; val reach = max(q.swing, max(abs(q.high), abs(q.low)) * 0.2).coerceAtLeast(1e-3); val v = ScopeSet.VOLTS.firstOrNull { it * rows >= reach } ?: ScopeSet.VOLTS.last(); val centre = ScopeSet.ROWS / 2.0 - ScopeSet.ROWS * (k++ + 0.5) / used; c.copy(volts = v, shift = Math.round((centre - (q.low + q.high) / 2 / v) * 10) / 10.0) }) }
    }
}

/** Averages of one signal between two readings, for the multimeter. */
class Tally { private var last = Double.NaN; private var sum = 0.0; private var sq = 0.0; private var len = 0.0; private var x = 0.0
    fun add(t: Double, v: Double) { if (!last.isNaN() && t > last) { val dt = t - last; sum += v * dt; sq += v * v * dt; len += dt }; last = t; x = v }
    val time get() = len; val mean get() = if (len > 0) sum / len else x; /** The part that changes, as an effective value. */ val ripple get() = if (len > 0) sqrt(max(0.0, sq / len - mean * mean)) else 0.0
    fun reset() { sum = 0.0; sq = 0.0; len = 0.0 } }
