package bench.sim

/** One box in a guided form. [choices] makes it a pick list. */
data class FormField(val key: String, val label: String, val default: String, val hint: String = "", val choices: List<String> = emptyList(), val optional: Boolean = false)

/** A guided form for one analysis. It and the typed command are two views of the same text, so editing either updates the other. */
class AnalysisForm(val kind: String, val title: String, val about: String, val fields: List<FormField>, private val order: List<String>) {
    fun command(v: Map<String, String>): String {
        fun x(k: String) = (v[k] ?: fields.first { it.key == k }.default).trim()
        val words = order.map { k -> when (k) { "uic" -> if (x(k) == "yes") "uic" else ""; else -> x(k).let { if (' ' in it && !it.startsWith("{")) it.replace(" ", "") else it } } }.toMutableList()
        if (kind == "tran") { val (stop, start, max) = Triple(x("stop"), x("start"), x("max"))
            val head = if (start.isEmpty() && max.isEmpty()) listOf(stop) else listOf("0", stop, start.ifEmpty { "0" }) + listOf(max).filter { it.isNotEmpty() }
            return (listOf(".tran") + head + listOf(words.last())).filter { it.isNotEmpty() }.joinToString(" ") }
        return (listOf(".$kind") + words).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Reads a command back into the boxes, or null when the form cannot show it faithfully. */
    fun read(command: String): Map<String, String>? {
        val t = words.findAll(command.trim().removePrefix(".")).map { it.value }.toMutableList(); if (t.removeFirstOrNull()?.lowercase() != kind) return null
        if (kind == "tran") { val uic = t.removeAll { it.equals("uic", true) }; if (t.isEmpty() || t.size > 4 || t.any { it.equals("startup", true) }) return null
            val step = t.takeIf { it.size > 1 }?.get(0); if (step != null && Regex("0+(\\.0*)?").matchEntire(step) == null && t.size > 1) return null // a print step has no box
            return mapOf("stop" to if (t.size == 1) t[0] else t[1], "start" to (t.getOrNull(2)?.takeIf { it != "0" } ?: ""), "max" to (t.getOrNull(3) ?: ""), "uic" to if (uic) "yes" else "no") }
        if (t.size > order.size) return null
        val out = LinkedHashMap<String, String>()
        order.forEachIndexed { i, k -> val f = fields.first { it.key == k }; val x = t.getOrNull(i); if (x == null && !f.optional) return null
            if (x != null && f.choices.isNotEmpty() && f.choices.none { it.equals(x, true) }) return null; out[k] = x?.let { w -> f.choices.firstOrNull { it.equals(w, true) } ?: w } ?: "" }
        return out
    }

    companion object {
        private val words = Regex("""\{[^}]*\}|[vi]\([^)]*\)|\S+""", RegexOption.IGNORE_CASE)
        private val sweep = listOf(FormField("scale", "Spacing", "dec", "dec spreads points evenly per tenfold, lin spreads them evenly", listOf("dec", "oct", "lin")), FormField("points", "Points", "50", "per decade or octave, or the total for lin"), FormField("from", "Start frequency", "1", "Hz"), FormField("to", "Stop frequency", "100k", "Hz"))
        val all = listOf(
            AnalysisForm("tran", "Transient", "What happens over time, like an oscilloscope.", listOf(FormField("stop", "Stop time", "10m", "s"), FormField("start", "Start saving at", "", "s", optional = true), FormField("max", "Largest step", "", "s. Leave empty to choose automatically", optional = true), FormField("uic", "Start from power-off", "no", "Uses the initial voltages you set instead of first finding a steady state", listOf("no", "yes"))), listOf("stop", "start", "max", "uic")),
            AnalysisForm("ac", "AC sweep", "How the circuit treats each frequency. Needs a source with an AC amplitude.", sweep, listOf("scale", "points", "from", "to")),
            AnalysisForm("op", "Operating point", "Steady voltages and currents, shown on the schematic.", emptyList(), emptyList()),
            AnalysisForm("dc", "DC sweep", "Steps a source slowly and records the steady result.", listOf(FormField("src", "Source", "V1"), FormField("from", "From", "0"), FormField("to", "To", "5"), FormField("step", "Step", "0.1"),
                FormField("src2", "Second source", "", "Leave empty for a single sweep", optional = true), FormField("from2", "From", "", optional = true), FormField("to2", "To", "", optional = true), FormField("step2", "Step", "", optional = true)), listOf("src", "from", "to", "step", "src2", "from2", "to2", "step2")),
            AnalysisForm("noise", "Noise", "Noise made by the parts themselves.", listOf(FormField("out", "Output", "V(out)"), FormField("src", "Input source", "V1")) + sweep, listOf("out", "src", "scale", "points", "from", "to")),
            AnalysisForm("tf", "Transfer function", "Small-signal DC gain, input resistance and output resistance.", listOf(FormField("out", "Output", "V(out)"), FormField("src", "Input source", "V1")), listOf("out", "src")),
            AnalysisForm("pz", "Poles and zeros", "The natural frequencies that decide stability and roll-off.", listOf(FormField("inp", "Input +", "in"), FormField("inn", "Input −", "0"), FormField("outp", "Output +", "out"), FormField("outn", "Output −", "0"), FormField("drive", "Input is", "vol", "vol for a voltage, cur for a current", listOf("vol", "cur")), FormField("find", "Find", "pz", "pz for both, pol for poles, zer for zeros", listOf("pz", "pol", "zer"))), listOf("inp", "inn", "outp", "outn", "drive", "find")),
            AnalysisForm("sens", "Sensitivity", "How strongly each part value affects one DC voltage.", listOf(FormField("out", "Output", "V(out)")), listOf("out")),
            AnalysisForm("loop", "Loop gain", "Stability of a feedback loop: phase margin and gain margin. Place one Loop probe in the feedback path.", sweep.map { if (it.key == "to") it.copy(default = "10meg") else it }, listOf("scale", "points", "from", "to")),
        )
        fun of(command: String) = all.firstOrNull { it.kind == command.trim().removePrefix(".").substringBefore(' ').lowercase() }
    }
}

/** Reduces a waveform for drawing: every pixel column keeps its lowest and highest value, so a one-sample glitch is never lost. */
object Decimate {
    /** Returns x,y pairs in drawing order for the part of the trace between [x0] and [x1]. [x] must not decrease. */
    fun columns(x: DoubleArray, y: DoubleArray, x0: Double, x1: Double, columns: Int): DoubleArray {
        if (x.isEmpty() || columns < 1 || !(x1 > x0)) return DoubleArray(0)
        fun first(v: Double): Int { var lo = 0; var hi = x.size; while (lo < hi) { val m = (lo + hi) ushr 1; if (x[m] < v) lo = m + 1 else hi = m }; return lo }
        // One sample beyond each edge, so the line runs off the screen instead of stopping short.
        val a = (first(x0) - 1).coerceAtLeast(0); val b = (first(x1) + 1).coerceAtMost(x.size)
        if (b - a <= columns * 4) return DoubleArray((b - a) * 2) { if (it % 2 == 0) x[a + it / 2] else y[a + it / 2] }
        val out = DoubleArray((columns + 2) * 8); var n = 0
        fun put(i: Int) { out[n++] = x[i]; out[n++] = y[i] }
        var i = a
        while (i < b) {
            val col = if (x[i] < x0) -1 else ((x[i] - x0) / (x1 - x0) * columns).toInt().coerceAtMost(columns)
            var lo = i; var hi = i; var j = i
            while (j < b && (if (x[j] < x0) -1 else ((x[j] - x0) / (x1 - x0) * columns).toInt().coerceAtMost(columns)) == col) { if (y[j] < y[lo]) lo = j; if (y[j] > y[hi]) hi = j; j++ }
            put(i); if (minOf(lo, hi) != i) put(minOf(lo, hi)); if (lo != hi && maxOf(lo, hi) != j - 1) put(maxOf(lo, hi)); if (j - 1 != i) put(j - 1)
            i = j
        }
        return out.copyOf(n)
    }
}

/** Marks on an axis at round numbers. */
object Ticks {
    fun linear(from: Double, to: Double, about: Int): List<Double> {
        if (!(to > from) || !(to - from).isFinite()) return emptyList()
        val raw = (to - from) / about.coerceAtLeast(1); val p = Math.pow(10.0, Math.floor(Math.log10(raw))); val steps = listOf(0.5, 1.0, 2.0, 5.0, 10.0); val i = steps.indices.first { it > 0 && steps[it] * p >= raw * 0.999 }
        fun at(step: Double) = (Math.ceil(from / step - 1e-9).toLong()..Math.floor(to / step + 1e-9).toLong()).map { val v = it * step; if (Math.abs(v) < step * 1e-9) 0.0 else v }
        // A range such as -480 to 490 would otherwise show nothing but 0.
        return at(steps[i] * p).takeIf { it.size >= minOf(3, about) } ?: at(steps[i - 1] * p)
    }
    /** Whole decades, with [minor] marks at 2 to 9 when few decades are visible. Input and output are the values themselves. */
    fun log(from: Double, to: Double): Pair<List<Double>, List<Double>> {
        val a = Math.floor(Math.log10(from)).toInt(); val b = Math.ceil(Math.log10(to)).toInt(); val dec = (a..b).map { Math.pow(10.0, it.toDouble()) }.filter { it in from * 0.999..to * 1.001 }
        val minor = (a..b).flatMap { d -> (2..9).map { it * Math.pow(10.0, d.toDouble()) } }.filter { it in from..to }
        return dec to minor
    }
}
