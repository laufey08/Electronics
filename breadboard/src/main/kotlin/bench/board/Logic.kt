package bench.board

import kotlin.math.*

/** What a line carries, so that messages can be read out of it. */
enum class Role(val label: String) { NONE("Plain"), SDA("SDA"), SCL("SCL"), SERIAL("Serial"), SCK("SCK"), MOSI("MOSI"), MISO("MISO"), CS("CS"), ONE_WIRE("1-Wire") }
data class LogicSet(val roles: List<Role> = List(Logic.LINES) { Role.NONE }, /** Bits a second, or 0 to find it out. */ val baud: Int = 0, /** 0 to 3, as in data sheets: clock idles low or high, read at the first or the second edge. */ val mode: Int = 0,
    /** Above it a line counts as high; 0 takes half of the highest voltage seen. */ val threshold: Double = 0.0, /** How many seconds the screen shows. */ val window: Double = 10e-3, /** The line whose edge is waited for, or -1. */ val trigger: Int = -1, val edge: Edge = Edge.FALLING) {
    companion object { val BAUDS = listOf(300, 1200, 2400, 4800, 9600, 14400, 19200, 28800, 38400, 57600, 115200, 230400, 250000, 500000, 1000000) } }
/** Something that was said on a [line], from one moment to another. [bad] when it breaks the rules of its protocol. */
data class Word(val line: Int, val from: Double, val to: Double, val text: String, val bad: Boolean = false)

/** The memory of an eight-line logic analyser. It keeps only the moments at which a line changed. */
class Logic(private val size: Int = 1 shl 17) {
    private val t = DoubleArray(size); private val v = IntArray(size); private var n = 0L; private var now = 0; private var top = 0f
    /** Lines with a probe on them, as bits. */ var present = 0; private set
    var last = Double.NaN; private set; private var begin = Double.NaN
    /** Nothing from this moment on may be thrown away. */ var keep = Double.NaN
    /** When the last awaited edge came, until [arm]. */ var hit = Double.NaN; private set; private var armed = -1; private var up = false
    fun clear() { n = 0; now = 0; top = 0f; present = 0; last = Double.NaN; begin = Double.NaN; keep = Double.NaN; hit = Double.NaN }
    fun arm(s: LogicSet) { armed = s.trigger; up = s.edge == Edge.RISING; hit = Double.NaN; keep = Double.NaN }
    val level get() = top / 2.0
    /** [read] gives the voltage of a line, or NaN when there is no probe. */
    fun add(time: Double, threshold: Double, read: (Int) -> Float) { if (n > 0 && time < last) clear(); val first = last.isNaN(); if (first) begin = time; last = time; var s = now; var p = 0
        for (i in 0 until LINES) { val x = read(i); if (x.isNaN()) { s = s and (1 shl i).inv(); continue }; p = p or (1 shl i); if (x > top) top = x; val mid = if (threshold > 0) threshold else max(top / 2.0, 0.4); /* A little gap between up and down, or noise would count as edges. */ if (x > mid * 1.1) s = s or (1 shl i) else if (x < mid * 0.9) s = s and (1 shl i).inv() }
        present = p; if (s == now && !first) return; if (n >= size && !keep.isNaN() && t[at(n - size + 1)] > keep) return
        val was = now; now = s; val i = at(n); t[i] = time; v[i] = s; n++
        if (!first && armed >= 0 && hit.isNaN() && (s xor was) shr armed and 1 == 1 && (s shr armed and 1 == 1) == up) hit = time }
    private fun at(k: Long) = (k % size).toInt()
    private val low get() = max(0, n - size)
    /** The first moment that is still known. */ val oldest get() = if (n == 0L) begin else t[at(low)]
    private fun first(time: Double): Long { var lo = low; var hi = n; while (lo < hi) { val m = (lo + hi) / 2; if (t[at(m)] < time) lo = m + 1 else hi = m }; return lo }
    /** The state at a moment, and then every change of one line until [to]. */
    fun edges(line: Int, from: Double, to: Double, each: (Double, Boolean) -> Unit) { if (n == 0L) return; var k = first(from); var s = v[at(max(low, k - 1))] shr line and 1 == 1; each(from, s); while (k < n) { val i = at(k); if (t[i] > to) return; val x = v[i] shr line and 1 == 1; if (x != s) { each(t[i], x); s = x }; k++ } }
    /** The nearest edge of a line before or after a moment. */
    fun next(line: Int, from: Double, forward: Boolean): Double? { if (n == 0L) return null; val k = first(from); fun x(i: Long) = v[at(i)] shr line and 1
        if (forward) { for (i in max(k, low + 1) until n) if (t[at(i)] > from + 1e-12 && x(i) != x(i - 1)) return t[at(i)] } else for (i in min(k, n) - 1 downTo low + 1) if (t[at(i)] < from - 1e-12 && x(i) != x(i - 1)) return t[at(i)]; return null }
    /** Frequency and the share of time that a line is high, over whole periods in a stretch of time. Null when there are none. */
    fun measure(line: Int, from: Double, to: Double): Pair<Double, Double>? { val ups = ArrayList<Double>(); var high = 0.0; var part = 0.0; var since = Double.NaN; edges(line, from, to) { x, s -> if (x > from) { if (s) { if (ups.isNotEmpty()) part += high; high = 0.0; ups += x; since = x } else if (!since.isNaN()) high = x - since } }; if (ups.size < 2) return null; val all = ups.last() - ups.first(); return (ups.size - 1) / all to part / all }

    /** Every message that can be read. */
    fun words(s: LogicSet): List<Word> { if (n < 2) return emptyList(); val out = ArrayList<Word>(); fun line(r: Role) = s.roles.indexOf(r).takeIf { it >= 0 && present shr it and 1 == 1 }
        val c = line(Role.SCL); val d = line(Role.SDA); if (c != null && d != null) i2c(c, d, out)
        line(Role.SCK)?.let { k -> for (r in listOf(Role.MOSI, Role.MISO)) line(r)?.let { spi(k, it, line(Role.CS), s.mode, out) } }; for (i in s.roles.indices) if (present shr i and 1 == 1) when (s.roles[i]) { Role.SERIAL -> serial(i, if (s.baud > 0) s.baud.toDouble() else baud(i) ?: continue, out); Role.ONE_WIRE -> oneWire(i, out); else -> {} }
        return out.sortedBy { it.from } }

    private fun i2c(c: Int, d: Int, out: MutableList<Word>) { var byte = 0; var bits = -1; var from = 0.0; var address = false; var ends = 0
        for (k in low + 1 until n) { val a = v[at(k - 1)]; val b = v[at(k)]; val x = t[at(k)]; val clock = b shr c and 1 == 1; val rose = clock && a shr c and 1 == 0; val held = clock && !rose; val sda = b shr d and 1; val was = a shr d and 1
            if (held && sda != was) { if (sda == 0) { out += Word(d, x, x, if (bits >= 0) "Restart" else "Start"); bits = 0; byte = 0; address = true; ends = 0 } else { if (bits >= 0) out += Word(d, x, x, "Stop", bits !in 0..1); bits = -1 }; continue }
            if (!rose || bits < 0) continue; if (bits == 0) from = x
            if (bits < 8) { byte = byte shl 1 or sda; bits++ } else { val say = if (address) "0x%02X %s".format(byte shr 1, if (byte and 1 == 1) "read" else "write") else "0x%02X".format(byte)
                // The last byte that a chip reads is refused on purpose; that is how it says enough.
                out += Word(d, from, x, say + if (sda == 1) " NAK" else "", sda == 1 && address); address = false; bits = 0; byte = 0; ends++ } } }
    private fun spi(c: Int, d: Int, cs: Int?, mode: Int, out: MutableList<Word>) { val up = mode == 0 || mode == 3; var bits = 0; var byte = 0; var from = 0.0; var before = Double.NaN; var beat = Double.NaN
        for (k in low + 1 until n) { val a = v[at(k - 1)]; val b = v[at(k)]; val x = t[at(k)]; if (cs != null && b shr cs and 1 == 1) { bits = 0; byte = 0; continue }; if (a shr c and 1 == b shr c and 1 || (b shr c and 1 == 1) != up) continue
            // Without a select line a long rest separates the bytes.
            if (cs == null && !beat.isNaN() && x - before > 4 * beat) { bits = 0; byte = 0 }; if (bits == 0) from = x else beat = x - before; before = x; byte = byte shl 1 or (b shr d and 1); if (++bits == 8) { out += Word(d, from, x, "0x%02X".format(byte)); bits = 0; byte = 0 } } }
    /** The shortest pulse is one bit long, and nearly always one of the usual speeds. */
    fun baud(line: Int): Double? { var short = Double.MAX_VALUE; var since = Double.NaN; edges(line, oldest, last) { x, _ -> if (!since.isNaN() && since > oldest) short = min(short, x - since); since = x }; if (short == Double.MAX_VALUE) return null; val b = 1 / short; return LogicSet.BAUDS.minBy { abs(ln(it / b)) }.takeIf { abs(it / b - 1) < 0.06 }?.toDouble() ?: b }
    private fun serial(line: Int, baud: Double, out: MutableList<Word>) { val bit = 1 / baud; fun state(x: Double) = v[at((first(x) - 1).coerceIn(low, n - 1))] shr line and 1
        var free = Double.NEGATIVE_INFINITY
        for (k in low + 1 until n) { val x = t[at(k)]; if (x < free || v[at(k - 1)] shr line and 1 == 0 || v[at(k)] shr line and 1 == 1) continue; if (x + 9.6 * bit > last) return
            var byte = 0; for (i in 0..7) byte = byte or (state(x + (1.5 + i) * bit) shl i); val ok = state(x + 9.5 * bit) == 1 && state(x + 0.5 * bit) == 0; out += Word(line, x, x + 10 * bit, letter(byte), !ok); free = x + 9.5 * bit } }
    private fun oneWire(line: Int, out: MutableList<Word>) { var bits = 0; var byte = 0; var from = 0.0; var down = Double.NaN; var reset = false
        edges(line, oldest, last) { x, s -> if (!s) { down = x; return@edges }; if (down.isNaN()) return@edges; val w = x - down
            if (w > 400e-6) { out += Word(line, down, x, "Reset"); bits = 0; byte = 0; reset = true } else if (reset && w in 60e-6..300e-6) { out += Word(line, down, x, "Present"); reset = false }
            else { reset = false; if (bits == 0) from = down; byte = byte or ((if (w < 20e-6) 1 else 0) shl bits); if (++bits == 8) { out += Word(line, from, x, "0x%02X".format(byte)); bits = 0; byte = 0 } } } }
    companion object { const val LINES = 8
        val NAMES = List(LINES) { "D$it" }
        fun letter(b: Int) = when (b) { 10 -> "LF"; 13 -> "CR"; 9 -> "TAB"; 32 -> "space"; in 33..126 -> "${b.toChar()}"; else -> "0x%02X".format(b) } }
}
