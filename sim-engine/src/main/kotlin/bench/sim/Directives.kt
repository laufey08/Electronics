package bench.sim

import bench.model.*

/** One `.step`: a parameter, the temperature, or a model name, and the values it takes. */
data class Sweep(val target: String, val kind: Kind, val values: List<String>) { enum class Kind { PARAM, TEMP, MODEL } }

data class Directives(
    val analyses: List<String>, val meas: List<Meas>, val steps: List<Sweep>, val params: List<Param>,
    val circuit: List<String>, val refused: List<String>,
) { data class Meas(val analysis: String?, val name: String, val text: String) }

object DirectiveParser {
    val ANALYSES = setOf("op", "tran", "ac", "dc", "noise", "tf", "pz", "sens", "four", "loop")
    /** These can run programs or read files, so text from a project never reaches the engine with them in it. */
    private val refusedWords = setOf(".control", ".endc", ".exec", ".shell", ".system", ".csparam", ".end")
    private val measHead = Regex("""^\.meas(?:ure)?\s+(?:(tran|ac|dc|op|noise|tf)\s+)?(\w+)\s+(.+)$""", RegexOption.IGNORE_CASE)

    /** Splits text into logical lines, joining SPICE "+" continuations and dropping comments. */
    fun lines(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val l = raw.substringBefore(';').trimEnd().trimStart()
            when {
                l.isEmpty() || l.startsWith("*") -> {}
                l.startsWith("+") && out.isNotEmpty() -> out[out.lastIndex] += " " + l.drop(1).trim()
                else -> out += l
            }
        }
        return out
    }

    fun parse(texts: List<String>): Directives {
        val an = ArrayList<String>(); val me = ArrayList<Directives.Meas>(); val st = ArrayList<Sweep>()
        val pa = ArrayList<Param>(); val ci = ArrayList<String>(); val no = ArrayList<String>()
        var skipping = false
        for (l in texts.flatMap(::lines)) {
            val word = l.takeWhile { !it.isWhitespace() }.lowercase()
            if (word == ".control") skipping = true
            if (skipping || word in refusedWords) { no += l; if (word == ".endc") skipping = false; continue }
            when {
                word.removePrefix(".") in ANALYSES && word.startsWith(".") -> an += l.drop(1)
                word == ".meas" || word == ".measure" -> measHead.matchEntire(l)?.destructured?.let { (a, n, t) ->
                    me += Directives.Meas(a.lowercase().ifEmpty { null }, n, t) } ?: run { no += l }
                word == ".step" -> step(l)?.let { st += it } ?: run { no += l }
                word == ".param" || word == ".params" -> params(l)?.let { pa += it } ?: run { ci += l }
                else -> ci += l
            }
        }
        return Directives(an, me, st, pa, ci, no)
    }

    private val assign = Regex("""([A-Za-z_]\w*)\s*=\s*(\{[^}]*\}|'[^']*'|[^\s=]+(?:\s*[-+*/^(),]\s*[^\s=]+)*)(?=\s+[A-Za-z_]\w*\s*=|\s*$)""")
    /** Null for .param lines with functions, which are left to ngspice. */
    private fun params(l: String): List<Param>? {
        val body = l.substringAfter(' ').trim()
        val found = assign.findAll(body).toList()
        if (found.isEmpty() || found.joinToString("") { it.value }.filterNot { it.isWhitespace() } != body.filterNot { it.isWhitespace() }) return null
        return found.map { Param(it.groupValues[1], it.groupValues[2].trim('\'')) }
    }

    fun step(line: String): Sweep? {
        var t = line.trim().split(Regex("\\s+")).drop(1)
        if (t.isEmpty()) return null
        var log = 0; var octave = false
        if (t[0].lowercase() in setOf("lin", "dec", "oct")) { octave = t[0].lowercase() == "oct"; log = if (t[0].lowercase() == "lin") 0 else 1; t = t.drop(1) }
        val kind = when {
            t[0].equals("param", true) -> { t = t.drop(1); Sweep.Kind.PARAM }
            t[0].equals("temp", true) -> Sweep.Kind.TEMP
            t[0].equals("model", true) -> { t = t.drop(1); Sweep.Kind.MODEL }
            else -> return null
        }
        val target = t.firstOrNull() ?: return null
        t = t.drop(1)
        if (t.firstOrNull().equals("list", true)) return t.drop(1).ifEmpty { null }?.let { Sweep(target, kind, it) }
        if (kind == Sweep.Kind.MODEL || t.size < 3) return null
        val (a, b, n) = t.take(3).map { Units.parse(it)?.value ?: return null }
        val v = ArrayList<Double>()
        if (log == 1 || (t.size > 3 && t[3].lowercase() in setOf("dec", "oct"))) {
            if (a <= 0 || b <= 0 || n <= 0) return null
            val base = if (octave || t.getOrNull(3).equals("oct", true)) 2.0 else 10.0
            val count = Math.floor(n * Math.log(b / a) / Math.log(base) + 1e-9).toInt()
            for (i in 0..count) v += a * Math.pow(base, i / n)
            if (v.last() < b * (1 - 1e-9)) v += b
        } else {
            if (n == 0.0 || (b - a) / n < 0) return null
            val count = Math.floor((b - a) / n + 1e-9)
            if (count > MAX_STEPS) return null
            for (i in 0..count.toInt()) v += a + i * n
        }
        return if (v.size > MAX_STEPS) null else Sweep(target, kind, v.map { it.toString() })
    }

    const val MAX_STEPS = 1000
}
