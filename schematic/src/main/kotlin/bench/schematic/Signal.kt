package bench.schematic

import bench.model.*
import kotlin.math.*

/** What a bench supply or generator can give out. */
enum class Waveform(val label: String) { DC("DC"), SINE("Sine"), SQUARE("Square"), TRIANGLE("Triangle"), RAMP("Ramp"), PULSE("Pulse"), BITS("Random bits") }

/**
 * The front panel of the one box that is supply and generator: a mode switch and a few knobs, instead of SPICE text.
 * [level] is the voltage in DC mode and the middle otherwise. [swing] is the distance from the middle to the top. [duty] is the part of the time that a pulse is high.
 */
/** One setting of the front panel. [turn] runs from 0 to 1 along its slider; a typed number may go further, anywhere in [range]. */
class Control(val key: String, val label: String, val unit: String, val value: Double, val turn: Double, val range: ClosedFloatingPointRange<Double>, val turned: (Double) -> Signal, val typed: (Double) -> Signal) { val text get() = if (unit == "%") "${round(value * 10).let { if (it % 10 == 0.0) (it / 10).toInt() else it / 10 }} %" else Units.format(value, unit, 4) }

data class Signal(val shape: Waveform, val level: Double = 0.0, val swing: Double = 1.0, val hertz: Double = 1000.0, val duty: Double = 0.5) {
    /** The text that the simulator reads. Edges take a thousandth of a period, for no real generator is quicker than it can be. */
    fun text(): String { val t = 1 / hertz; val lo = n(level - swing); val hi = n(level + swing); val e = t / 1000
        return when (shape) { Waveform.DC -> n(level); Waveform.SINE -> "SINE(${n(level)} ${n(swing)} ${n(hertz)})"; Waveform.SQUARE -> "PULSE($lo $hi 0 ${n(e)} ${n(e)} ${n(t / 2 - e)} ${n(t)})"
            Waveform.TRIANGLE -> "PULSE($lo $hi 0 ${n(t / 2 - e / 2)} ${n(t / 2 - e / 2)} ${n(e)} ${n(t)})"; Waveform.RAMP -> "PULSE($lo $hi 0 ${n(t - 2 * e)} ${n(e)} ${n(e)} ${n(t)})"; Waveform.PULSE -> "PULSE($lo $hi 0 ${n(e)} ${n(e)} ${n((t * duty - e).coerceAtLeast(e))} ${n(t)})"; Waveform.BITS -> "BITS($lo $hi ${n(hertz)})" } }
    /** Turns the switch and keeps every knob where it makes sense: 5 V DC becomes a wave between 0 and 5 V, and back. */
    fun to(s: Waveform): Signal = when { s == shape -> this; s == Waveform.DC -> copy(shape = s, level = level + swing); shape == Waveform.DC -> (if (level == 0.0) 1.0 else abs(level)).let { v -> copy(shape = s, level = if (level == 0.0) 0.0 else level / 2, swing = if (level == 0.0) v else v / 2) }; else -> copy(shape = s) }

    // A squared scale for size and a stretched one for frequency, so that small values can be set as finely as large ones.
    fun controls(): List<Control> = buildList {
        add(Control("level", if (shape == Waveform.DC) "Voltage" else "Middle", "V", level, (level + 30) / 60, -1e5..1e5, { copy(level = volts(it * 60 - 30)) }) { copy(level = it) }); if (shape == Waveform.DC) return@buildList
        add(Control("swing", "Amplitude, middle to top", "V", swing, sqrt(swing.coerceAtLeast(0.0) / 30), 1e-6..1e5, { t -> copy(swing = (t * t * 30).let { if (it < 1) round(it * 100) / 100 else volts(it) }.coerceAtLeast(0.01)) }) { copy(swing = it) })
        add(Control("hertz", if (shape == Waveform.BITS) "Bits per second" else "Frequency", if (shape == Waveform.BITS) "bit/s" else "Hz", hertz, (log10(hertz) + 1) / 8, 1e-3..1e9, { copy(hertz = "%.2g".format(java.util.Locale.ROOT, 10.0.pow(it * 8 - 1)).toDouble()) }) { copy(hertz = it) })
        if (shape == Waveform.PULSE) add(Control("duty", "Time high", "%", duty * 100, duty, 1.0..99.0, { copy(duty = (round(it * 100) / 100).coerceIn(0.01, 0.99)) }) { copy(duty = it / 100) }) }
    /** How far the big knob on the box is turned, or the small one. */
    fun turn(big: Boolean): Double = (if (shape == Waveform.DC) (if (big) level / 30 + 1 else (abs(level) * 2) % 2) / 2 else controls()[if (big) 1 else 2].turn).coerceIn(0.0, 1.0)
    /** Turns a knob on the box [by] whole turns. The big one is volts; the small one is hundredths of a volt for DC, or else the frequency. */
    fun twist(big: Boolean, by: Double): Signal = if (shape == Waveform.DC) { val top = max(30.0, abs(level)); copy(level = (if (big) volts(level + by * 30) else round((level + by) * 100) / 100).coerceIn(-top, top)) } else controls()[if (big) 1 else 2].let { it.turned((it.turn + by).coerceIn(0.0, 1.0)) }

    companion object {
        private fun volts(x: Double) = round(x * 20) / 20
        /** Six digits, written so that nobody has to guess whether "m" is milli or mega. */
        private fun n(x: Double): String = if (x == 0.0) "0" else Units.format(x, "", 6).replace("µ", "u")
        private val call = Regex("(?i)^\\s*(sin|sine|pulse|bits)\\s*\\(([^)]*)\\)\\s*$")
        /** Null when the text says more than the panel can show, such as a delay or a list of points; then only the text can be edited. */
        fun of(text: String): Signal? { Units.parse(text)?.let { return Signal(Waveform.DC, it.value) }; val m = call.matchEntire(text) ?: return null; val a = m.groupValues[2].trim().split(Regex("[\\s,]+")).map { Units.parse(it)?.value ?: return null }
            if (m.groupValues[1].lowercase().startsWith("sin")) return if (a.size < 3 || a[2] <= 0 || a.drop(3).any { it != 0.0 }) null else Signal(Waveform.SINE, a[0], a[1], a[2])
            if (m.groupValues[1].equals("bits", true)) return if (a.size != 3 || a[2] <= 0) null else Signal(Waveform.BITS, (a[0] + a[1]) / 2, (a[1] - a[0]) / 2, a[2])
            if (a.size < 7 || a[2] != 0.0 || a[6] <= 0) return null; val t = a[6]; val (rise, fall, on) = a.subList(3, 6); val mid = (a[0] + a[1]) / 2; val s = Signal(Waveform.PULSE, mid, (a[1] - a[0]) / 2, 1 / t, ((on + (rise + fall) / 2) / t).coerceIn(0.0, 1.0))
            fun near(x: Double, y: Double) = abs(x - y) < 0.004 * t
            return if (near(rise, t / 2) && near(fall, t / 2)) s.copy(shape = Waveform.TRIANGLE, duty = 0.5) else if (near(rise, t) && near(fall, 0.0)) s.copy(shape = Waveform.RAMP, duty = 0.5) else if (rise + fall > t / 20) null else if (near(on, t / 2)) s.copy(shape = Waveform.SQUARE, duty = 0.5) else s }
    }
}
