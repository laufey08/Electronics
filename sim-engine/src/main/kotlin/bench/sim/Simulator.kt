package bench.sim

import bench.model.*
import kotlin.math.*
import kotlin.random.Random

/** One finished run. [label] says which sweep values it used, and is empty for a single run. */
class Run(val label: String, val variation: Map<String, String>, val plots: List<Plot>, val measured: Map<String, Double?>)

class SimResult(val runs: List<Run>, val problems: List<Problem>, val notes: List<String>, val log: String, val deck: List<String>, val chips: List<ChipOutput> = emptyList()) {
    val ok get() = runs.isNotEmpty() && runs.all { it.plots.isNotEmpty() }
}

/** Runs one deck. The app sends it to the simulator process; tests call ngspice directly. */
fun interface DeckRunner { fun run(lines: List<String>, commands: List<String>, ltspice: Boolean): RawRun }

sealed interface Spread {
    /** [seed] is stored with the result so a surprising run can be repeated exactly. */
    data class MonteCarlo(val runs: Int, val seed: Long, val gaussian: Boolean = true) : Spread
    data object WorstCase : Spread
}

class Simulator(private val lib: PartSource, private val runner: DeckRunner) {
    /**
     * @param command an analysis such as ".tran 5m"; the other directives come from the schematic text.
     * @param onRun called before each run with its number and the total; return false to stop early.
     */
    fun simulate(project: Project, command: String, spread: Spread? = null, /** The nets are given and must not be read from the drawing again, as for a circuit on the breadboard. */ wired: Boolean = false, onRun: (Int, Int) -> Boolean = { _, _ -> true }): SimResult {
        val p = if (wired) project else project.withNets(lib)
        val d = DirectiveParser.parse(p.schematic.directives.map { it.text } + command)
        val analysis = d.analyses.lastOrNull() ?: return fail("No analysis was chosen", "Pick one in Analysis setup, for example .tran 5m")
        val problems = ArrayList<Problem>()
        d.refused.forEach { problems += Problem("The line \"$it\" was left out", null, "BENCH does not run engine scripts from project text, for your safety.", false) }
        val scope = ParamScope(p.circuit.params + d.params)
        val cmd = try { Commands.forEngine(analysis, scope) } catch (e: ExprException) { return fail("The analysis command could not be read", e.message.orEmpty()) }
        // The one line that ngspice reads as a command and not as a circuit, so nothing but names and numbers may be in it.
        if (!cmd.matches(Regex("[a-z0-9_ .,()+#-]+", RegexOption.IGNORE_CASE))) return fail("The analysis command could not be read", "It contains a character that does not belong in an analysis.")
        val kind = cmd.substringBefore(' ')
        val variations = try { variations(p, d, spread, scope) } catch (e: ExprException) { return fail("The sweep could not be set up", e.message.orEmpty()) }
        val loop = analysis.trim().removePrefix(".").startsWith("loop", true)
        val meas = d.meas.filter { it.analysis == null || it.analysis == kind }
        missingSource(p, cmd)?.let { return fail("The analysis uses $it, which is not in the circuit", "Check the source name in the analysis command.") }
        if (loop && p.circuit.parts.values.count { it.definition.v == LoopGain.PROBE } != 1) return fail("Loop gain needs exactly one loop probe", "Break the feedback path and place one Loop probe there.")
        val runs = ArrayList<Run>(); val notes = LinkedHashSet<String>(); var log = ""; var deckLines = emptyList<String>(); var chips = emptyList<ChipOutput>()
        if (spread is Spread.MonteCarlo) notes += "Monte Carlo seed ${spread.seed}"
        for ((i, v) in variations.withIndex()) {
            if (!onRun(i + 1, variations.size)) { notes += "Stopped after $i of ${variations.size} runs"; break }
            var raw: RawRun? = null; val halves = ArrayList<Plot>()
            for (q in if (loop) LoopGain.excite(p) else listOf(p)) {
            val deck = NetlistWriter(q, lib).write(d, v)
            deckLines = deck.lines; notes += deck.notes
            if (deck.problems.isNotEmpty()) { deck.problems.forEach { problems += Problem(it, null, "Fix this, then run again.") }; raw = null; break }
            var guess: RawRun? = null
            for ((note, extra) in RETRIES) {
                raw = try { runner.run(deck.lines.dropLast(1) + extra + ".end", listOf(engineSource(p, cmd)), deck.usesImported) }
                    catch (e: EngineDiedException) { log = e.log; problems += Problem("The simulator stopped unexpectedly", null, "Your project is safe. The engine log below shows its last messages."); null }
                if (raw?.ok == true && GUESSED in raw.log) { guess = guess ?: raw; continue }
                if (raw == null || raw.ok) { if (raw != null && note.isNotEmpty()) notes += note; break }
                if (!ErrorTranslator.isConvergence(raw.log)) break
            }
            if (raw?.ok != true || GUESSED in raw.log) guess?.let { raw = it; notes += "The engine could not work out the starting voltages. It switched the circuit on and waited 10 µs instead, so anything slower than that had not settled yet." }
            if (raw?.ok != true) break
            halves += raw.plots
            }
            if (raw == null) break
            log = raw.log; chips = raw.chips
            if (!raw.ok) { problems += ErrorTranslator.translate(raw.log, p); break }
            val plots = if (loop) listOf(LoopGain.combine(p, halves[0], halves[1])) else raw.plots
            for ((more, part) in if (kind == "dc") sweeps(plots, cmd) else listOf("" to plots)) {
                val done = LinkedHashMap<String, Double?>()
                for (m in meas) done[m.name.lowercase()] = try { Measure.eval(m.text, Signals(p, lib, part.first()), done) } catch (e: ExprException) {
                    if (runs.isEmpty()) problems += Problem("The measurement ${m.name} could not be read", null, e.message.orEmpty(), false); null }
                runs += Run(listOf(v.label, more).filter { it.isNotEmpty() }.joinToString(", "), v.models + v.params.mapValues { Units.format(it.value) }, part, done)
            }
        }
        return SimResult(runs, problems, notes.toList(), log, deckLines, chips)
    }

    /**
     * ngspice returns a DC sweep with two sources as one long list in which the first source starts over again and again, and a falling sweep backwards.
     * Everything that reads a trace expects one curve with rising x, so cut the list where x turns back and reverse falling pieces.
     */
    private fun sweeps(plots: List<Plot>, cmd: String): List<Pair<String, List<Plot>>> {
        val plot = plots.first(); val x = plot.sweep ?: return listOf("" to plots); if (x.size < 2) return listOf("" to plots)
        val t = cmd.split(' '); val falling = t[4].toDouble() < 0
        val cuts = listOf(0) + (1 until x.size).filter { if (falling) x[it] > x[it - 1] else x[it] < x[it - 1] } + x.size
        return cuts.zipWithNext().mapIndexed { i, (a, b) ->
            val order = IntArray(b - a) { if (falling) b - 1 - it else a + it }
            fun cut(d: DoubleArray) = DoubleArray(order.size) { d[order[it]] }
            val label = if (t.size >= 9) "${t[5].uppercase()}=${Units.format(t[6].toDouble() + i * t[8].toDouble())}" else ""
            label to listOf(Plot(plot.kind, plot.vectors.mapValues { (_, v) -> if (v.size == x.size) Vec(cut(v.re), v.im?.let(::cut)) else v }))
        }
    }

    /** A source called BAT is "vbat" to the engine, where the first letter says what a part is. */
    private fun engineSource(p: Project, cmd: String): String {
        val t = cmd.split(' ').toMutableList(); val at = when (t[0]) { "dc" -> listOf(1, 5); "noise", "tf" -> listOf(2); else -> emptyList() }
        for (i in at) { val part = p.circuit.parts.values.firstOrNull { Names.element(it.refDes) == t.getOrNull(i) } ?: continue
            val letter = lib.of(p.circuit, part)?.spice?.lines?.firstNotNullOfOrNull { Regex("^(?:[?!]\\w+ )?([a-z])@").find(it)?.groupValues?.get(1) } ?: continue; if (!t[i].startsWith(letter)) t[i] = letter + t[i] }
        return t.joinToString(" ")
    }

    private fun missingSource(p: Project, cmd: String): String? {
        val t = cmd.split(' '); val names = when (t[0]) { "dc" -> t.drop(1).chunked(4).map { it[0] }; "noise" -> listOf(t[2]); "tf" -> listOf(t[2]); else -> emptyList() }
        val have = p.circuit.parts.values.map { Names.element(it.refDes) }.toSet() + "temp"
        return names.firstOrNull { it !in have }?.uppercase()
    }

    private fun fail(what: String, fix: String) = SimResult(emptyList(), listOf(Problem(what, null, fix)), emptyList(), "", emptyList())

    private fun variations(p: Project, d: Directives, spread: Spread?, scope: ParamScope): List<RunVariation> {
        var list = listOf(RunVariation())
        for (s in d.steps) {
            list = list.flatMap { base -> s.values.map { text ->
                val x = if (s.kind == Sweep.Kind.MODEL) null else scope.value(text)
                val label = listOf(base.label, "${s.target}=${x?.let { Units.format(it) } ?: text}").filter { it.isNotEmpty() }.joinToString(", ")
                when (s.kind) {
                    Sweep.Kind.PARAM -> RunVariation(base.params + (s.target to x!!), base.tempC, base.models, label = label)
                    Sweep.Kind.TEMP -> RunVariation(base.params, x, base.models, label = label)
                    Sweep.Kind.MODEL -> RunVariation(base.params, base.tempC, base.models + (s.target.lowercase() to text), label = label)
                }
            } }
            if (list.size > DirectiveParser.MAX_STEPS) throw ExprException("That is ${list.size} runs. The limit is ${DirectiveParser.MAX_STEPS}")
        }
        val toleranced = p.circuit.parts.values.filter { (it.tolerance ?: 0.0) > 0 }.sortedBy { it.refDes }
        fun with(label: String, m: Map<PartId, Double>) = list.map { b ->
            RunVariation(b.params, b.tempC, b.models, { m[it.id] ?: 1.0 }, listOf(b.label, label).filter { it.isNotEmpty() }.joinToString(", ")) }
        if (spread != null && toleranced.isEmpty()) throw ExprException("No part has a tolerance. Set one in the inspector first")
        return when (spread) {
            null -> list
            is Spread.MonteCarlo -> {
                val r = Random(spread.seed); val g = java.util.Random(spread.seed)
                (1..spread.runs.coerceIn(1, DirectiveParser.MAX_STEPS)).flatMap { n ->
                    // Gaussian: the tolerance band is three standard deviations, and parts outside it are rejected as a factory would.
                    with("run $n", toleranced.associate { t -> t.id to 1 + t.tolerance!! * if (spread.gaussian) generateSequence { g.nextGaussian() / 3 }.first { abs(it) <= 1 } else r.nextDouble(-1.0, 1.0) })
                }
            }
            Spread.WorstCase -> {
                if (toleranced.size > 8) throw ExprException("Worst case tries every combination, so it is limited to 8 toleranced parts. This circuit has ${toleranced.size}. Use Monte Carlo instead")
                with("nominal", emptyMap()) + (0 until (1 shl toleranced.size)).flatMap { bits ->
                    with(toleranced.withIndex().joinToString(" ") { (i, t) -> t.refDes + if (bits shr i and 1 == 1) "↑" else "↓" },
                        toleranced.withIndex().associate { (i, t) -> t.id to if (bits shr i and 1 == 1) 1 + t.tolerance!! else 1 - t.tolerance!! })
                }
            }
        }
    }

    companion object {
        /** ngspice's last resort: it runs the circuit for 10 µs and calls that steady, which can be far from the truth. */
        private const val GUESSED = "Transient op started"
        /** Tried in order when the engine cannot settle. Whichever works is always named in the result. */
        private val RETRIES = listOf(
            "" to emptyList(),
            "The engine needed more attempts per step than normal to settle (itl1=500, itl4=100)." to listOf(".options itl1=500 itl4=100"),
            "The engine only settled with the Gear method, which can hide real ringing. Check fast edges with care." to listOf(".options method=gear itl1=500 itl4=200"),
            "The engine only settled with looser accuracy (reltol=0.01). Treat small details as approximate." to listOf(".options method=gear reltol=0.01 abstol=1n vntol=10u itl1=1000 itl4=500 gmin=1e-10"),
        )
    }
}

/**
 * Loop gain without opening the loop, by Middlebrook's method in Tian's form: the probe first injects a voltage, then a current.
 * Because both are measured in both runs, loading and signals travelling backwards are accounted for.
 */
object LoopGain {
    const val PROBE = "loopprobe"
    fun excite(p: Project): List<Project> = listOf("1" to "0", "0" to "1").map { (v, i) ->
        p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (_, q) -> if (q.definition.v == PROBE) q.copy(values = mapOf("v" to v, "i" to i)) else q })) }

    fun combine(p: Project, a: Plot, b: Plot): Plot {
        val probe = p.circuit.parts.values.first { it.definition.v == PROBE }
        val net = p.circuit.nets.values.first { PinRef(probe.id, TerminalId("IN")) in it.pins }
        val v1 = a["v(${Names.node(net.name)})"] ?: a[Names.node(net.name)]!!; val v2 = b["v(${Names.node(net.name)})"] ?: b[Names.node(net.name)]!!
        val i1 = a["v_${Names.element(probe.refDes)}#branch"]!!; val i2 = b["v_${Names.element(probe.refDes)}#branch"]!!
        val n = v1.size; val re = DoubleArray(n); val im = DoubleArray(n)
        for (k in 0 until n) {
            val x = object { val ar = v1.re[k]; val ai = v1.im!![k]; val br = v2.re[k]; val bi = v2.im!![k]; val cr = i1.re[k]; val ci = i1.im!![k]; val dr = i2.re[k]; val di = i2.im!![k] }
            // D = 2(I1·V2 − V1·I2) + V1 + I2, and loop gain T = −1 / (1 − 1/D)  =  D / (1 − D).
            val dr = 2 * (x.cr * x.br - x.ci * x.bi - x.ar * x.dr + x.ai * x.di) + x.ar + x.dr
            val di = 2 * (x.cr * x.bi + x.ci * x.br - x.ar * x.di - x.ai * x.dr) + x.ai + x.di
            val m = (1 - dr) * (1 - dr) + di * di; re[k] = (dr * (1 - dr) - di * di) / m; im[k] = (di * (1 - dr) + dr * di) / m
        }
        return Plot("ac", mapOf("frequency" to a.vectors.getValue("frequency"), "loopgain" to Vec(re, im)))
    }

    class Margins(val crossover: Double?, val phaseMargin: Double?, val gainMargin: Double?)
    /** The gain is defined so that −1 is the point of oscillation, so phase margin is the distance from ±180°. */
    fun margins(plot: Plot): Margins {
        val f = plot.sweep!!; val g = plot["loopgain"]!!; val db = DoubleArray(g.size) { 20 * kotlin.math.log10(g.mag(it)) }
        val ph = DoubleArray(g.size) { g.phaseDeg(it) }; for (i in 1 until ph.size) ph[i] += 360 * kotlin.math.round((ph[i - 1] - ph[i]) / 360)
        val fc = Span.crossings(f, db, -1).firstOrNull(); val f180 = Span.crossings(f, DoubleArray(ph.size) { ph[it] + 180 }, -1).firstOrNull()
        return Margins(fc, fc?.let { 180 + Span.at(f, ph, it) }, f180?.let { -Span.at(f, db, it) })
    }
}

/** Turns the command the user sees into exactly what ngspice expects. */
object Commands {
    private val tokens = Regex("""\{[^}]*\}|[vi]\([^)]*\)|\S+""", RegexOption.IGNORE_CASE)

    fun forEngine(analysis: String, scope: ParamScope): String {
        val t = tokens.findAll(analysis.trim().removePrefix(".")).map { it.value }.toMutableList()
        val kind = t.removeAt(0).lowercase()
        fun num(s: String) = scope.value(s)
        fun need(n: Int, form: String) { if (t.size < n) throw ExprException("Write it as $form") }
        fun out(s: String) = s.lowercase().replace(Regex("""\(([^)]*)\)""")) { m -> "(" + m.groupValues[1].split(",").joinToString(",") { Names.node(it.trim()) } + ")" }
        return when (kind) {
            "op" -> "op"
            "tran" -> {
                val flags = t.filter { it.lowercase() in setOf("uic", "startup") }; t.removeAll(flags)
                need(1, ".tran <stop time> or .tran <step> <stop time> <start> <largest step>")
                val v = t.map(::num)
                // LTspice's one-value form gives only the stop time.
                var step = if (v.size == 1) 0.0 else v[0]; val stop = if (v.size == 1) v[0] else v[1]; val start = v.getOrElse(2) { 0.0 }
                if (stop <= 0 || start < 0 || start >= stop) throw ExprException("The stop time must be later than the start time")
                if (step <= 0) step = (stop - start) / 1000
                val max = v.getOrNull(3)?.takeIf { it > 0 } ?: ((stop - start) / 500).coerceAtMost(max(step, (stop - start) / 5000))
                if (stop / max > 2e7) throw ExprException("That needs more than 20 million steps. Use a larger step or a shorter time")
                "tran $step $stop $start $max" + if (flags.any { it.equals("uic", true) }) " uic" else ""
            }
            "ac" -> { need(4, ".ac dec <points> <start> <stop>"); "ac ${sweepWord(t[0])} ${num(t[1]).toInt()} ${num(t[2])} ${num(t[3])}" }
            "dc" -> { need(4, ".dc <source> <start> <stop> <step>"); t.chunked(4).joinToString(" ", "dc ") { c ->
                if (c.size < 4) throw ExprException("A second sweep also needs source, start, stop and step")
                if (num(c[3]) == 0.0) throw ExprException("The sweep step cannot be zero")
                "${c[0].lowercase()} ${num(c[1])} ${num(c[2])} ${num(c[3])}" } }
            "noise" -> { need(6, ".noise V(out) <source> dec <points> <start> <stop>"); "noise ${out(t[0])} ${t[1].lowercase()} ${sweepWord(t[2])} ${num(t[3]).toInt()} ${num(t[4])} ${num(t[5])}" }
            "loop" -> { need(4, ".loop dec <points> <start> <stop>"); "ac ${sweepWord(t[0])} ${num(t[1]).toInt()} ${num(t[2])} ${num(t[3])}" }
            "four" -> throw ExprException(".four reads a finished .tran. Run the transient, then open the Spectrum view")
            "tf" -> { need(2, ".tf V(out) <source>"); "tf ${out(t[0])} ${t[1].lowercase()}" }
            "pz" -> { need(6, ".pz <in+> <in-> <out+> <out-> vol pz"); "pz ${t.take(4).joinToString(" ") { Names.node(it) }} ${t[4].lowercase()} ${t[5].lowercase()}" }
            "sens" -> { need(1, ".sens V(out)"); "sens ${out(t[0])}" }
            else -> throw ExprException("Unknown analysis .$kind")
        }
    }

    private fun sweepWord(s: String) = s.lowercase().also { if (it !in setOf("dec", "oct", "lin")) throw ExprException("Use dec, oct or lin, not \"$s\"") }
}

/** Everything a screen or test may want to read out of a [Plot] by the name the user sees. */
class Signals(private val project: Project, private val lib: PartSource, val plot: Plot) : TraceSource {
    override val xName = when (plot.sweepName) { null -> "x"; "time", "frequency" -> plot.sweepName; else -> "sweep" }
    override val x: DoubleArray = plot.sweep ?: DoubleArray(1)
    override fun other(name: String) = plot[name]
    override fun current(ref: String, terminal: String?) = into(ref, terminal?.let(::TerminalId))
    private val byRef = project.circuit.parts.values.associateBy { it.refDes.lowercase() }

    override fun voltage(net: String): Vec? = if (Names.node(net) == "0") plot.sweep?.let { Vec(DoubleArray(it.size)) } ?: Vec(DoubleArray(1)) else plot[Names.node(net)] ?: plot["v(${Names.node(net)})"]

    /** Current into [terminal]. The last pin has no ammeter; Kirchhoff says it carries whatever the others do not. */
    private fun into(ref: String, terminal: TerminalId?): Vec? {
        val part = byRef[ref.lowercase()] ?: return null
        val terms = lib.of(project.circuit, part)?.terminals?.toList() ?: return null
        val t = terminal ?: terms.first()
        if (t != terms.last()) return plot[Names.current(ref, t)]
        val others = terms.dropLast(1).map { plot[Names.current(ref, it)] ?: return null }
        if (others.isEmpty()) return null
        return combine(others) { x -> -x.sum() }
    }

    /** Power taken in by the part: the sum over its pins of voltage times current. */
    override fun power(ref: String): Vec? {
        val part = byRef[ref.lowercase()] ?: return null
        val nets = project.circuit.nets.values.flatMap { n -> n.pins.map { it to n.name } }.toMap()
        val terms = lib.of(project.circuit, part)?.terminals?.toList() ?: return null
        val pairs = terms.mapNotNull { t -> val v = voltage(nets[PinRef(part.id, t)] ?: return@mapNotNull null) ?: return null; v to (into(ref, t) ?: return null) }
        if (pairs.isEmpty() || pairs.any { it.first.im != null }) return null
        val n = pairs.maxOf { it.second.size }
        return Vec(DoubleArray(n) { i -> pairs.sumOf { (v, c) -> v.re[min(i, v.size - 1)] * c.re[i] } })
    }

    private fun combine(v: List<Vec>, f: (List<Double>) -> Double) =
        Vec(DoubleArray(v[0].size) { i -> f(v.map { it.re[i] }) }, if (v[0].im == null) null else DoubleArray(v[0].size) { i -> f(v.map { it.im!![i] }) })
}
