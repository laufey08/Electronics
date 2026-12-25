package bench.board

import bench.model.*
import bench.sim.*
import kotlin.math.*

/** How much of a small sine comes through, and how late, for every frequency. [deg] is made to run on past 180 degrees instead of jumping. */
class Response(val hertz: DoubleArray, val db: DoubleArray, val deg: DoubleArray) {
    val top get() = db.max()
    /** Gain and phase at any frequency in between. */
    fun at(f: Double): Pair<Double, Double> { val k = hertz.indexOfFirst { it >= f }.let { if (it < 0) hertz.size - 1 else max(1, it) }; val u = (ln(f / hertz[k - 1]) / ln(hertz[k] / hertz[k - 1])).coerceIn(0.0, 1.0); return db[k - 1] + (db[k] - db[k - 1]) * u to deg[k - 1] + (deg[k] - deg[k - 1]) * u }
    /** Where the gain passes 3 dB below its highest: the edges of what is let through. */
    val edges: List<Double> get() { val y = top - 10 * log10(2.0); return (1 until db.size).filter { (db[it - 1] - y) * (db[it] - y) < 0 }.map { k -> hertz[k - 1] * (hertz[k] / hertz[k - 1]).pow((y - db[k - 1]) / (db[k] - db[k - 1])) } }
}
/** A Bode plotter: one source of the bench sends a small sine through the circuit as it is plugged together. */
object Bode {
    private val ac = Regex("""\bac\b(\s+[-+\d.][\w.+-]*){0,2}""", RegexOption.IGNORE_CASE)
    fun command(from: Double, to: Double, points: Int = 50) = ".ac dec $points $from $to"
    /** Only [source] sends the sine; all others stand still. */
    fun prepare(p: Project, source: PartId) = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (id, x) -> if (x.definition.v !in SOURCES && x.definition.v != "isource") x else x.copy(values = x.values.mapValues { (k, v) -> if (k == "value") v.replace(ac, "").trim() else v } + mapOf("ac" to if (id == source) "1" else "0", "acphase" to "0")) }))
    /** [input] may be missing: then the output is compared with the sine itself, which is 1 V. */
    fun read(plot: Plot, input: String?, output: String): Response? { val f = plot["frequency"]?.re ?: return null; fun v(n: String): Vec? = if (n == "0") Vec(DoubleArray(f.size), DoubleArray(f.size)) else plot[n]
        val o = v(output) ?: return null; val i = input?.let { v(it) ?: return null }
        val db = DoubleArray(f.size); val deg = DoubleArray(f.size); var turn = 0.0
        for (k in f.indices) { val or = o.re[k]; val oi = o.im?.get(k) ?: 0.0; val ir = i?.re?.get(k) ?: 1.0; val ii = i?.im?.get(k) ?: 0.0; val n = ir * ir + ii * ii; if (n < 1e-30) return null; val re = (or * ir + oi * ii) / n; val im = (oi * ir - or * ii) / n
            db[k] = 20 * log10(max(1e-10, hypot(re, im))); val a = Math.toDegrees(atan2(im, re)); if (k > 0) { val was = deg[k - 1]; while (a + turn - was > 180) turn -= 360; while (a + turn - was < -180) turn += 360 }; deg[k] = a + turn }
        return Response(f, db, deg) }
}
