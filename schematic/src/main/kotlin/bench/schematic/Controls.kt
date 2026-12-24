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

/** What can be turned on this part, if anything. Null when a formula sets the position, because turning would overwrite the formula. */
fun dialOf(d: PartDefinition?, part: Part): Dial? { if (d == null || part.model != null) return null; val f = d.fields.firstOrNull { it.key in dials } ?: return null; return dials.getValue(f.key).takeIf { it.turn(part.value(f)) != null } }

/** A switch or button: the field that holds its position. */
class Lever(private val field: Field) { val key get() = field.key
    fun at(part: Part) = field.choices.indexOf(part.value(field)).coerceAtLeast(0)
    fun next(part: Part) = field.choices[(at(part) + 1) % field.choices.size] }
fun leverOf(d: PartDefinition?, part: Part): Lever? = d?.fields?.firstOrNull { it.key == "state" && it.choices.size > 1 }?.takeIf { part.model == null }?.let(::Lever)

/** A knob on the sheet, in grid units. */
class Knob(val part: Part, val dial: Dial, val x: Double, val y: Double, val value: String) { val turn get() = dial.turn(value) ?: 0.0 }
