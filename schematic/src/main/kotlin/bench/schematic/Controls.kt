package bench.schematic

import bench.model.*
import kotlin.math.*

/** Something that turns: a knob, or how much light or heat reaches a sensor. Positions run from 0 to 1. */
class Dial(val key: String, val min: Double, val max: Double, private val step: Double, private val log: Boolean = false, val unit: String, /** What is shown for 1. */ val scale: Double = 1.0, private val show: (Double) -> String) {
    /** The value at a position, rounded to what a person would set. */
    fun text(turn: Double): String { val t = turn.coerceIn(0.0, 1.0)
        val v = if (!log) (min + t * (max - min)).let { round(it / step) * step } else { val x = min * (max / min).pow(t); val d = 10.0.pow(floor(log10(x) + 1e-9) - 1); round(x / d) * d }
        return java.math.BigDecimal(v).round(java.math.MathContext(6)).stripTrailingZeros().toPlainString() }
    fun turn(value: String): Double? = Units.parse(value)?.value?.let { v -> (if (log) ln(max(v, min) / min) / ln(max / min) else (v - min) / (max - min)).coerceIn(0.0, 1.0) }
    /** What can be typed, in [unit]. */
    val range get() = min * scale..max * scale
    fun typed(x: Double): String = java.math.BigDecimal(x / scale).round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()
    fun label(value: String): String = Units.parse(value)?.value?.let(show) ?: value
}
private val dials = listOf(
    Dial("wiper", 0.0, 1.0, 0.01, unit = "%", scale = 100.0) { "${(it * 1000).roundToInt().let { p -> if (p % 10 == 0) "${p / 10}" else "${p / 10.0}" }} %" },
    Dial("load", 0.0, 1.0, 0.01, unit = "%", scale = 100.0) { "load ${(it * 100).roundToInt()} %" },
    Dial("lux", 0.1, 100_000.0, 1.0, log = true, unit = "lx") { Units.format(it, "lx", 2) },
    Dial("t", -40.0, 125.0, 1.0, unit = "°C") { "${Units.format(it)} °C" }).associateBy { it.key }

private fun Part.value(f: Field) = values[f.key] ?: f.default

private val made = java.util.concurrent.ConcurrentHashMap<String, Dial>()
/** Units that take a prefix, as in 2.2 kHz. The others are shown as they are: 0.3 mm, not 300 µmm. */ private val prefixed = setOf("Hz", "lx", "V", "A", "Ω")
private fun dial(f: Field): Dial? = dials[f.key] ?: if (f.dial.isEmpty() || f.choices.isNotEmpty()) null else made.getOrPut("${f.key} ${f.dial} ${f.unit}") { val w = f.dial.split(' '); fun n(i: Int) = Units.parse(w[i])!!.value
    Dial(f.key, n(0), n(1), n(2), w.getOrNull(3) == "log", f.unit) { v -> if (f.unit in prefixed) Units.format(v, f.unit) else java.math.BigDecimal(v).round(java.math.MathContext(4)).stripTrailingZeros().toPlainString() + if (f.unit.isEmpty()) "" else " ${f.unit}" } }

/** What can be turned on this part. Without those whose position comes from a formula, because turning would overwrite the formula. */
fun dialsOf(d: PartDefinition?, part: Part): List<Dial> = if (d == null || part.model != null) emptyList() else d.fields.mapNotNull { f -> dial(f)?.takeIf { it.turn(part.value(f)) != null } }
fun dialOf(d: PartDefinition?, part: Part): Dial? = dialsOf(d, part).firstOrNull()

/** A switch or button: the field that holds its position. */
class Lever(private val field: Field) { val key get() = field.key
    fun at(part: Part) = field.choices.indexOf(part.value(field)).coerceAtLeast(0)
    val label get() = field.label; val choices get() = field.choices
    fun next(part: Part) = field.choices[(at(part) + 1) % field.choices.size]
    /** What a tap on the place that belongs to choice [k] does: a switch flips, a key goes down or comes up again. */
    fun tap(part: Part, k: Int) = if (choices.size == 2) next(part) else choices[if (at(part) == k) 0 else k] }
/** Everything on the part that flips: its own position first, then switches and keys that are tapped one by one. */
fun leversOf(d: PartDefinition?, part: Part): List<Lever> = if (d == null || part.model != null) emptyList() else d.fields.filter { it.choices.size > 1 && (it.key == "state" || it.dial == "tap") }.sortedByDescending { it.key == "state" }.map(::Lever)
/** The one that moves when the part as a whole is tapped. */
fun leverOf(d: PartDefinition?, part: Part): Lever? = leversOf(d, part).firstOrNull { it.key == "state" }
/** The position of every setting that a drawing can depend on: which choice, or the number itself. */
fun positions(d: PartDefinition?, part: Part): Map<String, Int> = d?.fields.orEmpty().mapNotNull { f -> (if (f.choices.isNotEmpty()) f.choices.indexOf(part.value(f)).coerceAtLeast(0) else if (f.dial.isEmpty()) null else Units.parse(part.value(f))?.value?.roundToInt())?.let { f.key to it } }.toMap()

/** A knob on the sheet, in grid units. */
class Knob(val part: Part, val dial: Dial, val x: Double, val y: Double, val value: String, /** Written to the right of it, or null for its value underneath. */ val name: String? = null) { val turn get() = dial.turn(value) ?: 0.0 }
