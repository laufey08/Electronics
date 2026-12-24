package bench.sim

import bench.model.*
import kotlin.math.*
import kotlin.random.Random

/** One finished run. [label] says which sweep values it used, and is empty for a single run. */
class Run(val label: String, val variation: Map<String, String>, val plots: List<Plot>, val measured: Map<String, Double?>)

class SimResult(val runs: List<Run>, val problems: List<Problem>, val notes: List<String>, val log: String, val deck: List<String>) {
    val ok get() = runs.isNotEmpty() && runs.all { it.plots.isNotEmpty() }
}

/** Runs one deck. The app sends it to the simulator process; tests call ngspice directly. */
fun interface DeckRunner { fun run(lines: List<String>, steps: List<SpiceEngine.Step>, ltspice: Boolean): RawRun }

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
    fun simulate(project: Project, command: String, spread: Spread? = null, onRun: (Int, Int) -> Boolean = { _, _ -> true }): SimResult {
        val p = project.withNets(lib)
        val d = DirectiveParser.parse(p.schematic.directives.map { it.text } + command)
        val analysis = d.analyses.lastOrNull() ?: return fail("No analysis was chosen", "Pick one in Analysis setup, for example .tran 5m")
        val problems = ArrayList<Problem>()
        d.refused.forEach { problems += Problem("The line \"$it\" was left out", null, "BENCH does not run engine scripts from project text, for your safety.", false) }
        val scope = ParamScope(p.circuit.params + d.params)
        val cmd = try { Commands.forEngine(analysis, scope) } catch (e: ExprException) { return fail("The analysis command could not be read", e.message.orEmpty()) }
        val kind = cmd.substringBefore(' ')
        val variations = try { variations(p, d, spread, scope) } catch (e: ExprException) { return fail("The sweep could not be set up", e.message.orEmpty()) }
        val steps = listOf(SpiceEngine.Step(cmd, d.meas.filter { it.analysis == null || it.analysis == kind }.map { it.name to "$kind ${it.name} ${it.text}" }))
        val runs = ArrayList<Run>(); val notes = LinkedHashSet<String>(); var log = ""; var deckLines = emptyList<String>()
        if (spread is Spread.MonteCarlo) notes += "Monte Carlo seed ${spread.seed}"
        for ((i, v) in variations.withIndex()) {
            if (!onRun(i + 1, variations.size)) { notes += "Stopped after $i of ${variations.size} runs"; break }
            val deck = NetlistWriter(p, lib).write(d, v)
            deckLines = deck.lines; notes += deck.notes
            if (deck.problems.isNotEmpty()) { deck.problems.forEach { problems += Problem(it, null, "Fix this, then run again.") }; break }
            var raw: RawRun? = null
            for ((note, extra) in RETRIES) {
                raw = try { runner.run(deck.lines.dropLast(1) + extra + ".end", steps, deck.usesImported) }
                    catch (e: EngineDiedException) { log = e.log; problems += Problem("The simulator stopped unexpectedly", null, "Your project is safe. The engine log below shows its last messages."); null }
                if (raw == null || raw.ok) { if (raw != null && note.isNotEmpty()) notes += note; break }
                if (!ErrorTranslator.isConvergence(raw.log)) break
            }
            if (raw == null) break
            log = raw.log
            if (!raw.ok) { problems += ErrorTranslator.translate(raw.log, p); break }
            runs += Run(v.label, v.models + v.params.mapValues { Units.format(it.value) }, raw.plots, raw.measured)
        }
        return SimResult(runs, problems, notes.toList(), log, deckLines)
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
        /** Tried in order when the engine cannot settle. Whichever works is always named in the result. */
        private val RETRIES = listOf(
            "" to emptyList(),
            "The engine needed more attempts per step than normal to settle (itl1=500, itl4=100)." to listOf(".options itl1=500 itl4=100"),
            "The engine only settled with the Gear method, which can hide real ringing. Check fast edges with care." to listOf(".options method=gear itl1=500 itl4=200"),
            "The engine only settled with looser accuracy (reltol=0.01). Treat small details as approximate." to listOf(".options method=gear reltol=0.01 abstol=1n vntol=10u itl1=1000 itl4=500 gmin=1e-10"),
        )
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
            "tf" -> { need(2, ".tf V(out) <source>"); "tf ${out(t[0])} ${t[1].lowercase()}" }
            "pz" -> { need(6, ".pz <in+> <in-> <out+> <out-> vol pz"); "pz ${t.take(4).joinToString(" ") { Names.node(it) }} ${t[4].lowercase()} ${t[5].lowercase()}" }
            "sens" -> { need(1, ".sens V(out)"); "sens ${out(t[0])}" }
            else -> throw ExprException("Unknown analysis .$kind")
        }
    }

    private fun sweepWord(s: String) = s.lowercase().also { if (it !in setOf("dec", "oct", "lin")) throw ExprException("Use dec, oct or lin, not \"$s\"") }
}

/** Everything a screen or test may want to read out of a [Plot] by the name the user sees. */
class Signals(private val project: Project, private val lib: PartSource, private val plot: Plot) {
    private val byRef = project.circuit.parts.values.associateBy { it.refDes.lowercase() }

    fun voltage(net: String): Vec? = if (Names.node(net) == "0") plot.sweep?.let { Vec(DoubleArray(it.size)) } ?: Vec(DoubleArray(1)) else plot[Names.node(net)] ?: plot["v(${Names.node(net)})"]

    /** Current into [terminal]. The last pin has no ammeter; Kirchhoff says it carries whatever the others do not. */
    fun current(ref: String, terminal: TerminalId? = null): Vec? {
        val part = byRef[ref.lowercase()] ?: return null
        val terms = lib.of(project.circuit, part)?.terminals?.toList() ?: return null
        val t = terminal ?: terms.first()
        if (t != terms.last()) return plot[Names.current(ref, t)]
        val others = terms.dropLast(1).map { plot[Names.current(ref, it)] ?: return null }
        if (others.isEmpty()) return null
        return combine(others) { x -> -x.sum() }
    }

    /** Power taken in by the part: the sum over its pins of voltage times current. */
    fun power(ref: String): Vec? {
        val part = byRef[ref.lowercase()] ?: return null
        val nets = project.circuit.nets.values.flatMap { n -> n.pins.map { it to n.name } }.toMap()
        val terms = lib.of(project.circuit, part)?.terminals?.toList() ?: return null
        val pairs = terms.mapNotNull { t -> val v = voltage(nets[PinRef(part.id, t)] ?: return@mapNotNull null) ?: return null; v to (current(ref, t) ?: return null) }
        if (pairs.isEmpty() || pairs.any { it.first.im != null }) return null
        val n = pairs.maxOf { it.second.size }
        return Vec(DoubleArray(n) { i -> pairs.sumOf { (v, c) -> v.re[min(i, v.size - 1)] * c.re[i] } })
    }

    private fun combine(v: List<Vec>, f: (List<Double>) -> Double) =
        Vec(DoubleArray(v[0].size) { i -> f(v.map { it.re[i] }) }, if (v[0].im == null) null else DoubleArray(v[0].size) { i -> f(v.map { it.im!![i] }) })
}
