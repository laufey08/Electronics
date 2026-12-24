package bench.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** A parsed component value. [warning] is set when a person could reasonably have meant something else. */
data class ParsedValue(val value: Double, val warning: String? = null)

object Units {
    private val number = Regex("""^([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)\s*(.*)$""")
    private val rkm = Regex("""^([+-]?\d+)(meg|[a-zA-ZµμΩ])(\d+)([a-zA-ZΩ]*)$""", RegexOption.IGNORE_CASE)
    private val unitWords = setOf("", "f", "h", "v", "a", "s", "hz", "ohm", "ohms", "r", "ω", "w", "c", "k", "m", "deg", "db")

    private fun scale(s: String): Pair<Double, Int>? {
        val l = s.lowercase(Locale.ROOT)
        return when {
            l.startsWith("meg") -> 1e6 to 3
            l.startsWith("mil") -> 25.4e-6 to 3
            else -> when (l.firstOrNull()) {
                't' -> 1e12; 'g' -> 1e9; 'k' -> 1e3; 'm' -> 1e-3
                'u', 'µ', 'μ' -> 1e-6; 'n' -> 1e-9; 'p' -> 1e-12; 'f' -> 1e-15
                else -> null
            }?.let { it to 1 }
        }
    }

    /**
     * Parses a value by SPICE rules: case does not matter, "M" is milli, "MEG" is mega.
     * Also accepts the printed-on-the-part form (4k7, 2R2, 1meg5). Returns null if it is not a number.
     */
    fun parse(input: String): ParsedValue? {
        val text = input.trim().replace('−', '-')
        rkm.matchEntire(text)?.let { m ->
            val (whole, letter, frac, unit) = m.destructured
            if (letter.lowercase() != "e" && unit.lowercase() in unitWords) {
                val mult = if (letter.lowercase() in setOf("r", "v", "ω")) 1.0 else scale(letter)?.first
                if (mult != null) return ParsedValue(dec("$whole.$frac", mult), warn(letter, ""))
            }
        }
        val m = number.matchEntire(text) ?: return null
        val (digits, tail) = m.destructured
        val (mult, used) = scale(tail) ?: (1.0 to 0)
        // SPICE silently ignores trailing letters; we only ignore ones that are really units.
        if (tail.drop(used).trim().lowercase(Locale.ROOT) !in unitWords) return null
        val value = try { dec(digits, mult) } catch (e: ArithmeticException) { return null } catch (e: NumberFormatException) { return null } // 1e99999999999
        return if (value.isFinite()) ParsedValue(value, warn(tail.take(used), tail.drop(used))) else null
    }

    /** Multiplies in decimal, so 4k7 is exactly 4700 and not 4700.000000000001. */
    private fun dec(digits: String, mult: Double) =
        (digits.toBigDecimal() * mult.toBigDecimal()).toDouble()

    private fun warn(suffix: String, rest: String): String? = when {
        suffix == "M" -> "In SPICE, M means milli (0.001). For mega, type MEG."
        suffix.equals("f", true) && rest.isBlank() ->
            "In SPICE, F means femto (10⁻¹⁵), not farads. For farads, leave the letter out."
        else -> null
    }

    private val prefixes = mapOf(
        -15 to "f", -12 to "p", -9 to "n", -6 to "µ", -3 to "m", 0 to "", 3 to "k", 6 to "Meg", 9 to "G", 12 to "T",
    )

    /** Engineering notation for display, for example 4.7k. Without a unit it is text SPICE can read back, so a million is "Meg"; with one it is ordinary "MHz". */
    fun format(v: Double, unit: String = "", digits: Int = 4): String {
        if (v == 0.0) return if (unit.isEmpty()) "0" else "0 $unit"
        if (!v.isFinite()) return v.toString()
        val rounded = "%.${digits - 1}e".format(Locale.ROOT, v).toDouble()
        val exp = (floor(log10(abs(rounded)) / 3 + 1e-12).toInt() * 3).coerceIn(-15, 12)
        val mant = rounded / 10.0.pow(exp)
        val decimals = (digits - 1 - floor(log10(abs(mant)) + 1e-12).toInt()).coerceIn(0, 12)
        val text = "%.${decimals}f".format(Locale.ROOT, mant).let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }
        val prefix = prefixes.getValue(exp).let { if (it == "Meg" && unit.isNotEmpty()) "M" else it }
        return if (unit.isEmpty()) "$text$prefix" else "$text $prefix$unit"
    }
}
