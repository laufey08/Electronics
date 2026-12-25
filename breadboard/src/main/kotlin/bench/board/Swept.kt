package bench.board

import bench.model.*
import bench.schematic.*
import bench.sim.*

/** What a knob or switch does between two pins right now. [rises] is 1 when turning up makes it larger, -1 when smaller. */
class Swept(val from: String, val to: String, val value: Double, val unit: String, val rises: Int) {
    val pins get() = "$from–$to"
    /** A contact is open or closed, everything else has a value. */ val say get() = if (unit == "Ω" && value >= 1e8) "open" else if (unit == "Ω" && value <= 0.11 && rises == 0) "closed" else Units.format(value, unit, 3)
}
private val between = Regex("""^([rcib])@?\w* <([^>]+)> <([^>]+)> .*?\{=([^}]*)\}.*""")
/**
 * Read from the very lines that the simulator is given, so what is shown cannot differ from what is calculated.
 * Empty when nothing between two pins depends on [key].
 */
fun swept(d: PartDefinition, part: Part, key: String): List<Swept> { val dial = dialsOf(d, part).firstOrNull { it.key == key }
    fun number(name: String, set: String?): Double { val f = d.fields.firstOrNull { it.key == name } ?: throw ExprException("No field $name"); val v = if (name == key && set != null) set else part.values[name] ?: f.default; return if (f.choices.isNotEmpty()) f.choices.indexOf(v).coerceAtLeast(0).toDouble() else Units.parse(v)?.value ?: throw ExprException("$v is not a number") }
    return d.spice?.lines.orEmpty().mapNotNull { l -> val m = between.matchEntire(l) ?: return@mapNotNull null; val (kind, a, b, e) = m.destructured; if (!Regex("\\b$key\\b").containsMatchIn(e)) return@mapNotNull null
        try { fun at(set: String?) = Expr.eval(e) { number(it, set) }
            val now = at(null); val way = dial?.let { q -> val t = q.turn(part.values[key] ?: d.fields.first { it.key == key }.default) ?: 0.0; val up = at(q.text((t + 0.03).coerceAtMost(1.0))); val down = at(q.text((t - 0.03).coerceAtLeast(0.0))); up.compareTo(down) } ?: 0
            Swept(a, b, now, when (kind) { "r" -> "Ω"; "c" -> "F"; else -> "A" }, way) } catch (x: ExprException) { null } } }
