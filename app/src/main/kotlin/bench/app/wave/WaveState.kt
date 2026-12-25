package bench.app.wave

import androidx.compose.runtime.*
import bench.app.editor.Done
import bench.model.*
import bench.sim.*

class Shown(val text: String, val color: Int) { var visible by mutableStateOf(true) }
class Pane { val traces = mutableStateListOf<Shown>(); var lo by mutableStateOf<Double?>(null); var hi by mutableStateOf<Double?>(null); var logY by mutableStateOf(false) }
enum class View(val label: String) { PLOT("Plot"), MEASURE("Measure"), SPECTRUM("Spectrum"), XY("X-Y"), EYE("Eye"), TABLE("Table"), LOG("Log") }

/** What the waveform viewer shows. The horizontal range is shared by all panes, so they always line up. */
@Stable class WaveState {
    val panes = mutableStateListOf(Pane()); var view by mutableStateOf(View.PLOT)
    var x0 by mutableStateOf<Double?>(null); var x1 by mutableStateOf<Double?>(null)
    /** How far the latest run reached, for the axis while no trace is shown. */ var span by mutableStateOf<Pair<Double, Double>?>(null); var logX by mutableStateOf(false); var a by mutableStateOf<Double?>(null); var b by mutableStateOf<Double?>(null)
    var window by mutableStateOf(Fourier.Window.HANN); var xy by mutableStateOf<String?>(null); /** The trace of the eye diagram, and the time of one bit when it is not to be measured. */ var eye by mutableStateOf<String?>(null); var bit by mutableStateOf<Double?>(null)
    /** Ids of earlier runs drawn faintly behind the latest. */
    val compare = mutableStateListOf<Int>()
    /** The traces are only a first guess, so the first one that the user picks takes their place. */ private var guessed = false
    private var kind = ""; private var next = 0

    val all get() = panes.flatMap { it.traces }
    /** Keeps the user's traces when the same kind of analysis runs again; starts afresh when the axis means something else. */
    fun accept(d: Done, suggested: List<String>, guess: Boolean = false) { val k = d.result.runs[0].plots.firstOrNull { it.sweep != null }?.let { it.kind + it.sweepName } ?: return
        view = View.PLOT; span = d.result.runs[0].plots.first { it.sweep != null }.sweep!!.let { it.min() to it.max() }
        if (k != kind || all.isEmpty()) { kind = k; panes.clear(); panes += Pane(); next = 0; reset(); a = null; b = null; xy = null; logX = d.result.runs[0].plots.any { it.sweepName == "frequency" } && " lin " !in d.command; guessed = false; suggested.forEach { toggle(it, d) }; guessed = guess }
        else { reset(); val plot = d.result.runs[0].plots.first { it.sweep != null }; plot.sweep?.let { x -> a = a?.coerceIn(x.first(), x.last()); b = b?.coerceIn(x.first(), x.last()) } } }
    fun reset() { x0 = null; x1 = null; panes.forEach { it.lo = null; it.hi = null } }

    /** Adds a signal, or removes it when it is already there. Frequency results get a dB pane with a phase pane below. */
    fun toggle(text: String, d: Done) {
        if (guessed) { guessed = false; panes.clear(); panes += Pane(); next = 0 }
        val ac = d.result.runs[0].plots.firstOrNull { it.sweep != null }?.let { p -> p.sweepName == "frequency" && p.kind == "ac" } == true
        val want = if (ac && !Regex("(?i)^(db|ph|gd|re|im|mag|abs)\\(.*").matches(text)) listOf("dB($text)", "ph($text)") else listOf(text)
        if (want.any { w -> all.any { it.text.equals(w, true) } }) { panes.forEach { p -> p.traces.removeAll { t -> want.any { it.equals(t.text, true) } } }; tidy(); return }
        val c = next++
        if (want.size == 2) { while (panes.size < 2) panes += Pane(); panes[0].traces += Shown(want[0], c); panes[1].traces += Shown(want[1], c) }
        // Volts, amps and watts do not share an axis.
        else { val unit = unitOf(text); (panes.firstOrNull { p -> p.traces.isEmpty() || p.traces.all { unitOf(it.text) == unit } } ?: Pane().also { panes += it }).traces += Shown(text, c) } }
    fun remove(t: Shown) { panes.forEach { it.traces.remove(t) }; tidy() }
    fun replace(t: Shown, text: String) { panes.forEach { p -> val i = p.traces.indexOf(t); if (i >= 0) p.traces[i] = Shown(text, t.color) } }
    fun toNewPane(t: Shown) { panes.forEach { it.traces.remove(t) }; panes += Pane().also { it.traces += t }; tidy() }
    fun merge() { val t = all; panes.clear(); panes += Pane().also { it.traces += t } }
    private fun tidy() { panes.removeAll { it.traces.isEmpty() && panes.size > 1 }; if (panes.isEmpty()) panes += Pane() }

    companion object { fun unitOf(t: String): String { val s = t.trim().lowercase(); return when { s.startsWith("db(") -> "dB"; s.startsWith("ph(") -> "°"; s.startsWith("gd(") -> "s"; Regex("^-?i[a-z0-9]?\\([^()]*\\)$").matches(s) -> "A"; Regex("^-?v\\([^()]*\\)(\\s*[-+]\\s*v\\([^()]*\\))*$").matches(s) -> "V"; Regex("^-?p\\([^()]*\\)$").matches(s) || Regex("^v\\([^()]*\\)\\s*\\*\\s*i[a-z0-9]?\\([^()]*\\)$").matches(s) -> "W"; s.startsWith("d(v") -> "V/s"; s.startsWith("integ(v") -> "Vs"; else -> "" } } }
}

/** Everything needed to draw one trace for one run. Worked out once, away from the main thread. */
class Curve(val text: String, val color: Int, val run: Int, val label: String, val old: Boolean, val x: DoubleArray, val y: DoubleArray, val error: String? = null)

object Curves {
    fun make(w: List<Shown>, runs: List<Done>, latest: Done, lib: PartSource): List<Curve> = runs.flatMap { d -> d.result.runs.withIndex().flatMap { (i, r) ->
        val plot = r.plots.firstOrNull { it.sweep != null } ?: return@flatMap emptyList(); val sig = Signals(d.project, lib, plot); val x = plot.sweep!!
        w.map { t -> try { val v = Trace.eval(t.text, sig); Curve(t.text, t.color, i, r.label, d !== latest, x, if (v.im == null) v.re else DoubleArray(v.size) { v.mag(it) }) } catch (e: ExprException) { Curve(t.text, t.color, i, r.label, d !== latest, x, DoubleArray(0), e.message) } } } }
    fun csv(c: List<Curve>, xName: String): String { val out = StringBuilder(); val runs = c.filter { it.y.isNotEmpty() && !it.old }.groupBy { it.run }
        fun q(s: String) = if (s.any { it in ",\"\n" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        // Runs have their own time points, so each gets its own block of rows with the run named in the first column.
        val stepped = runs.size > 1; val names = runs.values.firstOrNull().orEmpty().map { it.text }; out.append((listOfNotNull(if (stepped) "run" else null, xName) + names).joinToString(",") { q(it) }).append('\n')
        for (l in runs.values) for (k in l[0].x.indices) { if (stepped) out.append(q(l[0].label)).append(','); out.append(l[0].x[k]); l.forEach { out.append(',').append(it.y[k]) }; out.append('\n') }
        return out.toString() }
}
