package bench.sim

import bench.model.*
import kotlin.math.*

/** Where a trace expression finds its signals. [x] is the horizontal axis. */
interface TraceSource {
    val x: DoubleArray
    val xName: String
    fun voltage(net: String): Vec?
    fun current(ref: String, terminal: String? = null): Vec?
    fun power(ref: String): Vec?
    fun other(name: String): Vec? = null
}

/** The calculator behind plotted traces and `.meas`: V(out)-V(in), V(a,b)*I(R1), dB(V(out)), d(V(x)), integ(I(C1)) and so on. */
class Trace private constructor(private val src: String, private val from: TraceSource) {
    private var pos = 0
    private val n = from.x.size

    private fun ws() { while (pos < src.length && src[pos].isWhitespace()) pos++ }
    private fun eat(c: Char): Boolean { ws(); return (pos < src.length && src[pos] == c).also { if (it) pos++ } }
    private fun fail(m: String): Nothing = throw ExprException(m)

    private fun sum(): Vec { var v = product(); while (true) v = if (eat('+')) join(v, product()) { a, b, c, d, o -> o(a + c, b + d) } else if (eat('-')) join(v, product()) { a, b, c, d, o -> o(a - c, b - d) } else return v }
    private fun product(): Vec {
        var v = unary()
        while (true) v = if (eat('*')) join(v, unary()) { a, b, c, d, o -> o(a * c - b * d, a * d + b * c) }
            else if (eat('/')) join(v, unary()) { a, b, c, d, o -> if (d == 0.0) o(a / c, b / c) else (c * c + d * d).let { m -> o((a * c + b * d) / m, (b * c - a * d) / m) } } else return v
    }
    private fun unary(): Vec = if (eat('-')) unary().let { v -> Vec(DoubleArray(v.size) { -v.re[it] }, v.im?.let { im -> DoubleArray(v.size) { -im[it] } }) } else if (eat('+')) unary() else power()
    private fun power(): Vec {
        val b = atom()
        if (!eat('^')) { ws(); if (!src.startsWith("**", pos)) return b; pos += 2 }
        val e = unary()
        if (b.im != null || e.im != null) { val r = realPart(b); return join(r, e) { a, _, c, _, o -> o(a.pow(c), 0.0) } }
        return join(b, e) { a, _, c, _, o -> o(a.pow(c), 0.0) }
    }

    private fun atom(): Vec {
        if (eat('(')) return sum().also { if (!eat(')')) fail("A closing bracket is missing in \"$src\"") }
        ws()
        Expr.numberAt.matchAt(src, pos)?.takeIf { it.value.isNotEmpty() && (src[pos].isDigit() || src[pos] == '.') }?.let { m ->
            pos += m.value.length; return const(Units.parse(m.value)?.value ?: fail("\"${m.value}\" is not a number")) }
        val name = ident.matchAt(src, pos)?.value ?: fail(if (pos < src.length) "Unexpected '${src[pos]}' in \"$src\"" else "\"$src\" ends too early")
        pos += name.length
        val f = name.lowercase()
        if (!eat('(')) return when (f) {
            "pi" -> const(PI); "e" -> const(E); from.xName, "x" -> Vec(from.x)
            else -> from.other(f) ?: fail("There is no signal called $name")
        }
        if (f == "v" || f == "p" || f == "i" || (f.length == 2 && f[0] == 'i')) {
            val end = src.indexOf(')', pos); if (end < 0) fail("A closing bracket is missing in \"$src\"")
            val a = src.substring(pos, end).split(',').map { it.trim() }; pos = end + 1
            return when {
                f == "v" -> { val v = a.map { from.voltage(it) ?: fail("There is no net called $it") }; if (v.size == 1) v[0] else join(v[0], v[1]) { p, q, r, s, o -> o(p - r, q - s) } }
                f == "p" -> from.power(a[0]) ?: fail("Power is not available for ${a[0]}")
                else -> { val ref = a[0].substringBefore(':'); from.current(ref, if (f.length == 2) f.drop(1).uppercase() else a[0].substringAfter(':', "").ifEmpty { null }) ?: fail("Current is not available for ${a[0]}") }
            }
        }
        val a = ArrayList<Vec>(); if (!eat(')')) { do a += sum() while (eat(',')); if (!eat(')')) fail("A closing bracket is missing in \"$src\"") }
        if (a.isEmpty()) fail("$name needs a value in the brackets")
        val v = a[0]
        fun map(g: (Double) -> Double) = realPart(v).let { r -> Vec(DoubleArray(r.size) { g(r.re[it]) }) }
        return when (f) {
            "abs", "mag", "m" -> Vec(DoubleArray(v.size) { v.mag(it) })
            "db" -> Vec(DoubleArray(v.size) { 20 * log10(v.mag(it)) })
            "ph", "phase", "arg" -> phase(v)
            "re", "real" -> Vec(v.re)
            "im", "imag" -> Vec(v.im ?: DoubleArray(v.size))
            "sqrt" -> map(::sqrt); "exp" -> map(::exp); "ln" -> map { ln(it) }; "log", "log10" -> map(::log10)
            "sin" -> map(::sin); "cos" -> map(::cos); "tan" -> map(::tan); "atan" -> map(::atan); "sgn" -> map(::sign); "u" -> map { if (it > 0) 1.0 else 0.0 }
            "min", "max" -> { if (a.size != 2) fail("$name needs two values"); join(a[0], a[1]) { p, _, q, _, o -> o(if (f == "min") min(p, q) else max(p, q), 0.0) } }
            "pow" -> { if (a.size != 2) fail("pow needs two values"); join(a[0], a[1]) { p, _, q, _, o -> o(p.pow(q), 0.0) } }
            "lp", "hp" -> { if (a.size != 2) fail("$name needs a signal and a frequency"); val y = full(v); val low = lowpass(y, realPart(a[1]).re[0]); if (f == "lp") low else Vec(DoubleArray(n) { y.re[it] - low.re[it] }) }
            "d", "deriv" -> derivative(full(v))
            "integ", "idt" -> integral(full(v))
            "gd" -> phase(v).let { p -> derivative(full(p)).let { d -> Vec(DoubleArray(n) { i -> -d.re[i] / 360 }) } }
            else -> fail("\"$name\" is not a function BENCH knows")
        }
    }

    private fun full(v: Vec) = if (v.size == n) v else Vec(DoubleArray(n) { v.re[0] })
    /** Phase in degrees without the ±180° jumps. */
    private fun phase(v: Vec): Vec { val p = DoubleArray(v.size) { v.phaseDeg(it) }; for (i in 1 until p.size) p[i] += 360 * round((p[i - 1] - p[i]) / 360); return Vec(p) }
    private fun derivative(v: Vec) = Vec(DoubleArray(n) { i -> val a = max(i - 1, 0); val b = min(i + 1, n - 1); val dx = from.x[b] - from.x[a]; if (dx == 0.0) 0.0 else (v.re[b] - v.re[a]) / dx })
    /** What one resistor and one capacitor would let through. */
    private fun lowpass(v: Vec, hertz: Double): Vec { if (hertz <= 0) fail("The frequency must be above zero"); val o = DoubleArray(n); if (n > 0) o[0] = v.re[0]; for (i in 1 until n) o[i] = o[i - 1] + ((v.re[i] + v.re[i - 1]) / 2 - o[i - 1]) * (1 - exp(-2 * PI * hertz * (from.x[i] - from.x[i - 1]))); return Vec(o) }
    private fun integral(v: Vec): Vec { val o = DoubleArray(n); for (i in 1 until n) o[i] = o[i - 1] + (v.re[i] + v.re[i - 1]) / 2 * (from.x[i] - from.x[i - 1]); return Vec(o) }

    private inline fun join(a: Vec, b: Vec, f: (Double, Double, Double, Double, (Double, Double) -> Unit) -> Unit): Vec {
        if (a.size != b.size && a.size != 1 && b.size != 1) fail("These signals have different lengths")
        val size = max(a.size, b.size); val re = DoubleArray(size); val im = if (a.im != null || b.im != null) DoubleArray(size) else null
        for (i in 0 until size) { val p = if (a.size == 1) 0 else i; val q = if (b.size == 1) 0 else i; f(a.re[p], a.im?.get(p) ?: 0.0, b.re[q], b.im?.get(q) ?: 0.0) { r, j -> re[i] = r; im?.set(i, j) } }
        return Vec(re, im)
    }

    companion object {
        private val ident = Regex("[A-Za-z_][A-Za-z_0-9#.]*")
        private fun const(x: Double) = Vec(doubleArrayOf(x))
        /** AC values are complex; functions such as sqrt and max act on their size. */
        private fun realPart(v: Vec) = if (v.im == null) v else Vec(DoubleArray(v.size) { v.mag(it) })
        /** Throws [ExprException] with a sentence that can be shown to the user. */
        fun eval(text: String, from: TraceSource): Vec {
            val t = Trace(text.trim(), from); val v = t.sum(); t.ws()
            if (t.pos < t.src.length) t.fail("Unexpected '${t.src[t.pos]}' in \"${t.src}\"")
            return t.full2(v)
        }
        private fun Trace.full2(v: Vec) = if (v.size == n) v else Vec(DoubleArray(n) { v.re[0] }, v.im?.let { im -> DoubleArray(n) { im[0] } })
    }
}

/** Numbers taken from part of a trace. Samples are unevenly spaced, so each formula weighs them by the time between them. */
class Span(x: DoubleArray, y: DoubleArray, from: Double = x.first(), to: Double = x.last()) {
    private val xs: DoubleArray; private val ys: DoubleArray
    init {
        val lo = from.coerceIn(x.first(), x.last()); val hi = to.coerceIn(lo, x.last())
        val i0 = (0 until x.size).firstOrNull { x[it] > lo } ?: x.size; val i1 = (x.size - 1 downTo 0).firstOrNull { x[it] < hi } ?: -1
        xs = doubleArrayOf(lo) + (if (i1 >= i0) x.copyOfRange(i0, i1 + 1) else DoubleArray(0)) + hi
        ys = doubleArrayOf(at(x, y, lo)) + (if (i1 >= i0) y.copyOfRange(i0, i1 + 1) else DoubleArray(0)) + at(x, y, hi)
    }
    val max get() = ys.max(); val min get() = ys.min(); val pp get() = max - min
    val integral get() = sum { a, b -> (a + b) / 2 }
    val avg get() = if (xs.last() == xs[0]) ys[0] else integral / (xs.last() - xs[0])
    /** Exact for straight lines between samples: the mean of y² over a segment is (a² + ab + b²)/3. */
    val rms get() = if (xs.last() == xs[0]) abs(ys[0]) else sqrt(sum { a, b -> (a * a + a * b + b * b) / 3 } / (xs.last() - xs[0]))
    private inline fun sum(f: (Double, Double) -> Double): Double { var s = 0.0; for (i in 1 until xs.size) s += f(ys[i - 1], ys[i]) * (xs[i] - xs[i - 1]); return s }

    companion object {
        fun at(x: DoubleArray, y: DoubleArray, t: Double): Double {
            if (t <= x.first()) return y.first(); if (t >= x.last()) return y.last()
            var i = x.binarySearch(t); if (i >= 0) return y[i]
            i = -i - 1; val f = (t - x[i - 1]) / (x[i] - x[i - 1]); return y[i - 1] + f * (y[i] - y[i - 1])
        }
        /** Every x where y passes zero. [dir] is +1 for rising, -1 for falling, 0 for both. */
        fun crossings(x: DoubleArray, y: DoubleArray, dir: Int = 0): List<Double> = (1 until x.size).mapNotNull { i ->
            val a = y[i - 1]; val b = y[i]
            if ((dir >= 0 && a < 0 && b >= 0) || (dir <= 0 && a > 0 && b <= 0)) x[i - 1] + a / (a - b) * (x[i] - x[i - 1]) else null }
    }
}

/** The `.meas` command, in both LTspice's and ngspice's spelling. */
object Measure {
    private val word = Regex("(?i)\\b(FROM|TO|AT|WHEN|TRIG|TARG|TD|VAL|RISE|FALL|CROSS)\\b\\s*=?\\s*")

    /** @param done results of earlier measurements, which PARAM and expressions may use. Null means it could not be found. */
    fun eval(text: String, src: TraceSource, done: Map<String, Double?>): Double? {
        val s = object : TraceSource by src { override fun other(name: String) = done[name]?.let { Vec(doubleArrayOf(it)) } ?: src.other(name) }
        fun trace(e: String): DoubleArray = Trace.eval(e, s).let { v -> if (v.im == null) v.re else DoubleArray(v.size) { v.mag(it) } }
        fun num(e: String) = trace(e.trim('{', '}', '\'', '"', ' '))[0]
        val op = text.trim().substringBefore(' ').uppercase(); val rest = text.trim().substringAfter(' ', "").trim()
        val marks = word.findAll(rest).toList()
        val head = (if (marks.isEmpty()) rest else rest.substring(0, marks[0].range.first)).trim()
        val parts = marks.mapIndexed { i, m -> m.groupValues[1].uppercase() to rest.substring(m.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: rest.length).trim() }
        /** [group] is WHEN, TRIG or TARG with the settings that follow it. */
        fun event(group: String, text0: String? = null): Double? {
            val i = parts.indexOfFirst { it.first == group }; if (i < 0 && text0 == null) return null
            val own = parts.drop(i + 1).takeWhile { it.first !in setOf("WHEN", "TRIG", "TARG", "FROM", "AT") }.toMap()
            val at = parts.getOrNull(i + 1)?.takeIf { it.first == "AT" }; val body = text0 ?: parts[i].second
            if (body.isEmpty() && at != null) return num(at.second)
            val eq = body.indexOf('=')
            val left = trace(if (eq < 0) body else body.substring(0, eq)); val right = own["VAL"]?.let(::trace) ?: if (eq < 0) return null else trace(body.substring(eq + 1))
            val diff = DoubleArray(left.size) { left[it] - right[it] }
            val which = listOf("RISE" to 1, "FALL" to -1, "CROSS" to 0).firstOrNull { it.first in own }
            val c = Span.crossings(s.x, diff, which?.second ?: 0).filter { it >= (own["TD"]?.let(::num) ?: Double.NEGATIVE_INFINITY) }
            val nth = which?.let { own.getValue(it.first) } ?: "1"
            return if (nth.equals("LAST", true)) c.lastOrNull() else c.getOrNull(num(nth).toInt() - 1)
        }
        val map = parts.toMap()
        return when (op) {
            "PARAM" -> num(rest)
            "WHEN" -> event("WHEN", head)
            "TRIG" -> { val a = marks.firstOrNull { it.groupValues[1].equals("TARG", true) } ?: return null
                val trig = eval("WHEN " + rest.substring(0, a.range.first), src, done) ?: if (parts.firstOrNull()?.first == "AT") num(parts[0].second) else return null
                (event("TARG") ?: return null) - trig }
            "FIND", "DERIV" -> { val t = map["AT"]?.let(::num) ?: event("WHEN") ?: return null
                val y = trace(if (op == "FIND") head else "d($head)"); if (t < s.x.first() || t > s.x.last()) null else Span.at(s.x, y, t) }
            "AVG", "MAX", "MIN", "PP", "RMS", "INTEG" -> {
                val lo = map["FROM"]?.let(::num) ?: map["TRIG"]?.let { event("TRIG") ?: return null } ?: s.x.first()
                val hi = map["TO"]?.let(::num) ?: map["TARG"]?.let { event("TARG") ?: return null } ?: s.x.last()
                val r = Span(s.x, trace(head), lo, hi)
                when (op) { "AVG" -> r.avg; "MAX" -> r.max; "MIN" -> r.min; "PP" -> r.pp; "RMS" -> r.rms; else -> r.integral } }
            else -> throw ExprException("\"$op\" is not a measurement BENCH knows")
        }
    }
}
