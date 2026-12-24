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
    /**
     * The only instructions that text from a project or a model file may hand to the engine. A list of what is allowed, not of what is
     * forbidden: ngspice also reads scripts, opens files and accepts shortened words, so a list of bad words always misses one.
     */
    private val allowed = setOf(".model", ".subckt", ".ends", ".global", ".func", ".param", ".params", ".ic", ".nodeset", ".temp", ".options", ".option", ".if", ".elseif", ".else", ".endif")
    /** Settings that name a file. No part or model BENCH supports needs one. */
    private val opensFile = Regex("""(?i)\b(d_process|d_cosim|d_source|d_state|file_?source|xfer|\w*file\w*\s*=)""")
    fun safe(line: String): Boolean = (if (line.startsWith(".")) line.takeWhile { !it.isWhitespace() }.lowercase() in allowed else line.firstOrNull()?.isLetter() == true) &&
        !opensFile.containsMatchIn(line) && line.none { it < ' ' && it != '\t' || it == '`' }
    private val measHead = Regex("""^\.meas(?:ure)?\s+(?:(tran|ac|dc|op|noise|tf)\s+)?(\w+)\s+(.+)$""", RegexOption.IGNORE_CASE)

    /** Splits text into logical lines, joining SPICE "+" continuations and dropping comments. */
    fun lines(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in text.lineSequence()) {
            // One kind of space, so that no later check can be passed by a word that ends in a tab.
            val l = raw.substringBefore(';').replace(Regex("[\\s\\p{Cntrl}]"), " ").trim()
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
        var skipping = false; var depth = 0
        for (l in texts.flatMap(::lines)) {
            val word = l.takeWhile { !it.isWhitespace() }.lowercase()
            // ngspice accepts any word that starts like these, and so does this.
            if (word.startsWith(".control")) skipping = true
            if (skipping) { no += l; if (word.startsWith(".endc")) skipping = false; continue }
            // A line without a dot is a note to the reader, except inside a .subckt that is written out on the sheet.
            if (!word.startsWith(".") && depth == 0) continue
            if (word == ".subckt") depth++; if (word == ".ends") depth--
            when {
                word.removePrefix(".") in ANALYSES && word.startsWith(".") -> an += l.drop(1)
                word == ".meas" || word == ".measure" -> measHead.matchEntire(l)?.destructured?.let { (a, n, t) ->
                    me += Directives.Meas(a.lowercase().ifEmpty { null }, n, t) } ?: run { no += l }
                word == ".step" -> step(l)?.let { st += it } ?: run { no += l }
                word == ".param" || word == ".params" -> params(l)?.let { pa += it } ?: run { if (safe(l)) ci += l else no += l }
                word in setOf(".include", ".inc", ".lib") -> ci += l // only says which imported file is meant; the writer never passes it on
                safe(l) -> ci += l
                else -> no += l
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
